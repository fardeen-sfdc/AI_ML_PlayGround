package com.dastaan.bench

import android.app.Application
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dastaan.bench.bench.DeviceInfo
import com.dastaan.bench.bench.MemorySampler
import com.dastaan.bench.director.Director
import com.dastaan.bench.director.Utterance
import com.dastaan.bench.llm.GemmaEngine
import com.dastaan.bench.ocr.GemmaVisionOcr
import com.dastaan.bench.ocr.MlKitDevanagariOcr
import com.dastaan.bench.ocr.OcrEngine
import com.dastaan.bench.pdf.PageRenderer
import com.dastaan.bench.text.UrduText
import com.dastaan.bench.tts.ArabicMode
import com.dastaan.bench.tts.PerformanceRenderer
import com.dastaan.bench.tts.ProsodyMap
import com.dastaan.bench.tts.SystemTts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BenchViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()
    private val prefs = app.getSharedPreferences("bench", 0)
    private val renderer = PageRenderer(app)
    private val gemma = GemmaEngine(app)
    private val tts = SystemTts(app)
    private val memory = MemorySampler()
    val outDir: File = File(app.getExternalFilesDir(null), "bench").apply { mkdirs() }

    // ---- UI state ----
    val bookUri = mutableStateOf(prefs.getString("book", null)?.let(Uri::parse))
    val bookPages = mutableStateOf(0)
    val bookName = mutableStateOf(prefs.getString("bookName", "") ?: "")
    val modelPath = mutableStateOf(prefs.getString("model", null)?.takeIf { File(it).exists() })
    val modelLoaded = mutableStateOf(false)
    val useGpu = mutableStateOf(true)
    val pagesText = mutableStateOf("7,14")
    val linesPerBand = mutableStateOf(4f)
    val arabicMode = mutableStateOf(ArabicMode.ARABIC_VOICE)
    val genre = mutableStateOf(com.dastaan.bench.director.Genre.GUIDE)
    val busy = mutableStateOf<String?>(null)
    val log = mutableStateListOf<String>()
    val ocrText = mutableStateOf("")
    val scriptPreview = mutableStateOf("")
    val urduVoices = mutableStateListOf<Voice>()
    val hindiVoices = mutableStateListOf<Voice>()
    val arabicVoices = mutableStateListOf<Voice>()
    val urduVoice = mutableStateOf<Voice?>(null)
    val arabicVoice = mutableStateOf<Voice?>(null)
    val lastAudio = mutableStateOf<File?>(null)

    private val ocrByPage = linkedMapOf<Int, String>()
    private var script: List<Utterance> = emptyList()
    private val report = JSONObject()
    private var player: MediaPlayer? = null

    init {
        report.put("started", stamp())
        report.put("device", DeviceInfo.json(app))
        bookUri.value?.let { u -> runCatching { bookPages.value = renderer.pageCount(u) } }
        viewModelScope.launch { refreshVoices() }
    }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun say(msg: String) {
        log.add(0, "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}  $msg")
    }

    private fun section(name: String): JSONArray =
        report.optJSONArray(name) ?: JSONArray().also { report.put(name, it) }

    /** Runs a job off the main thread, with memory sampling and error capture. */
    private fun job(label: String, block: suspend () -> Unit) {
        if (busy.value != null) return
        busy.value = label
        viewModelScope.launch {
            val sampler = memory.start(this)
            try {
                withContext(Dispatchers.Default) { block() }
            } catch (t: Throwable) {
                say("ERROR in $label: ${t.javaClass.simpleName}: ${t.message}")
                section("errors").put(JSONObject().put("step", label).put("error", t.toString()))
            } finally {
                sampler.cancel()
                say("$label: peak app memory ${memory.peakMb} MB")
                busy.value = null
                saveReport()
            }
        }
    }

    private fun pages(): List<Int> = pagesText.value.split(',', ' ')
        .flatMap { part ->
            val p = part.trim()
            when {
                p.isEmpty() -> emptyList()
                p.contains('-') -> {
                    val (a, b) = p.split('-').map { it.trim().toInt() }
                    (a..b).toList()
                }
                else -> listOf(p.toInt())
            }
        }.distinct()

    private fun groundTruth(page: Int): String? = runCatching {
        ctx.assets.open("gt/page_%03d.txt".format(page)).bufferedReader().readText()
    }.getOrNull()

    // ---- Setup ----

    fun setBook(uri: Uri) {
        val name = runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && i >= 0) c.getString(i) else null
            }
        }.getOrNull() ?: "book.pdf"
        val pages = runCatching { renderer.pageCount(uri) }
        bookUri.value = uri
        bookName.value = name
        bookPages.value = pages.getOrDefault(0)
        prefs.edit().putString("book", uri.toString()).putString("bookName", name).apply()
        pages.exceptionOrNull()?.let { say("Could not open $name: ${it.message}") }
            ?: say("Book selected: $name, ${bookPages.value} pages")
    }

    fun importModel(uri: Uri) = job("Import model") {
        val name = ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        } ?: "model.litertlm"
        val dest = File(ctx.filesDir, "models/$name").apply { parentFile?.mkdirs() }
        val t0 = SystemClock.elapsedRealtime()
        ctx.contentResolver.openInputStream(uri)!!.use { input ->
            dest.outputStream().use { out -> input.copyTo(out, 1 shl 20) }
        }
        modelPath.value = dest.absolutePath
        prefs.edit().putString("model", dest.absolutePath).apply()
        say("Model copied: $name, ${dest.length() / (1 shl 20)} MB in ${(SystemClock.elapsedRealtime() - t0) / 1000}s")
    }

    fun loadModel() = job("Load Gemma") {
        val path = modelPath.value ?: error("Import a Gemma .task model first")
        gemma.load(path, useGpu.value)
        modelLoaded.value = true
        val backend = if (useGpu.value) "GPU" else "CPU"
        say("Gemma loaded on $backend in ${gemma.lastLoadMs} ms")
        report.put("model", JSONObject()
            .put("file", File(path).name).put("size_mb", File(path).length() / (1 shl 20))
            .put("backend", backend).put("load_ms", gemma.lastLoadMs))
    }

    /** Small prompts that show quickly whether the model and backend produce sane output. */
    fun quickCheck() = job("Model check") {
        if (!gemma.isLoaded) error("Load the model first")
        val prompts = listOf(
            "Reply with only the number: what is 2 + 2?",
            "Translate this Urdu heading into English, reply with the translation only: حج کی استطاعت ہونا",
        )
        for (pr in prompts) {
            val g = gemma.generate(pr, maxChars = 400, timeoutMs = 90_000)
            say("Check \"${pr.take(30)}…\" → \"${g.text.take(160)}\" (${g.ms} ms, ${g.stop})")
            section("model_check").put(JSONObject().put("prompt", pr).put("answer", g.text.take(400))
                .put("ms", g.ms).put("stop", g.stop))
        }
        val uri = bookUri.value
        val page = pages().firstOrNull()
        if (uri != null && page != null) {
            val bmp = renderer.render(uri, page)
            val band = com.dastaan.bench.ocr.Layout.bands(com.dastaan.bench.ocr.Layout.cropToText(bmp), 2).getOrNull(1)
            if (band != null) {
                val img = com.dastaan.bench.ocr.Layout.fit(com.dastaan.bench.ocr.Layout.padToSquare(band), 1024)
                val f = File(outDir, "check_band_p$page.png")
                f.outputStream().use { img.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                val g = gemma.generate(com.dastaan.bench.ocr.GemmaVisionOcr.PROMPT, f, maxChars = 800, timeoutMs = 120_000)
                say("Check image (2 lines of p$page) → \"${g.text.take(200)}\" (${g.ms} ms, ${g.stop})")
                section("model_check").put(JSONObject().put("prompt", "image: 2 lines of page $page")
                    .put("answer", g.text.take(800)).put("ms", g.ms).put("stop", g.stop))
            }
        }
    }

    fun unloadModel() {
        gemma.close(); modelLoaded.value = false; say("Gemma unloaded")
    }

    // ---- Stage 2: OCR ----

    fun runGemmaOcr() = runOcr(GemmaVisionOcr(gemma, linesPerBand.value.toInt(), File(ctx.cacheDir, "bands")))
    fun runMlKitOcr() = runOcr(MlKitDevanagariOcr())

    /** Runs Gemma OCR at 4, 2 and 1 lines per band, so the accuracy of each shows in one go. */
    fun runOcrSweep() = job("OCR sweep 4/2/1 lines") {
        for (n in listOf(4, 2, 1)) ocrPages(GemmaVisionOcr(gemma, n, File(ctx.cacheDir, "bands")))
    }

    private fun runOcr(engine: OcrEngine) = job("OCR: ${engine.name}") { ocrPages(engine) }

    private suspend fun ocrPages(engine: OcrEngine) {
        val uri = bookUri.value ?: error("Pick a book PDF first")
        if (engine is GemmaVisionOcr && !gemma.isLoaded) error("Load the Gemma model first")
        val all = StringBuilder()
        for (page in pages()) {
            val bmp = renderer.render(uri, page)
            val t0 = SystemClock.elapsedRealtime()
            val text = engine.recognize(bmp)
            val ms = SystemClock.elapsedRealtime() - t0
            bmp.recycle()
            ocrByPage[page] = text
            File(outDir, "ocr_p${page}_${engine.name.replace(Regex("[^A-Za-z0-9]+"), "_")}.txt").writeText(text)
            val entry = JSONObject().put("engine", engine.name).put("page", page).put("ms", ms)
                .put("chars", text.length)
            if (engine is GemmaVisionOcr) {
                entry.put("bands", engine.lastBandCount).put("stops", JSONArray(engine.lastStops))
                File(ctx.cacheDir, "bands/band_0.png").takeIf { it.exists() }
                    ?.copyTo(File(outDir, "band_p${page}_0.png"), overwrite = true)
            }
            var line = "Page $page: ${ms / 1000.0}s, ${text.length} chars"
            groundTruth(page)?.let { gt ->
                val cer = UrduText.cer(gt, text)
                val (hit, total) = UrduText.wordHits(gt, text)
                entry.put("cer", "%.3f".format(Locale.US, cer)).put("words_right", hit).put("words_total", total)
                line += ", CER ${"%.1f".format(cer * 100)}%, words $hit/$total"
            }
            section("ocr").put(entry)
            say("${engine.name} – $line")
            all.append("— page $page —\n").append(text).append("\n\n")
            ocrText.value = all.toString()
        }
    }

    // ---- Stage 4: Director ----

    fun runDirector(useGemma: Boolean) = job(if (useGemma) "Director (Gemma)" else "Director (rules)") {
        if (useGemma && !gemma.isLoaded) error("Load the Gemma model first")
        val director = Director(if (useGemma) gemma else null, genre.value)
        val sources = if (ocrByPage.isNotEmpty()) ocrByPage.toMap()
        else pages().mapNotNull { p -> groundTruth(p)?.let { p to it } }.toMap()
        if (sources.isEmpty()) error("Run OCR first (or use a page that has a reference transcription, e.g. 7)")
        val all = mutableListOf<Utterance>()
        for ((page, text) in sources) {
            val t0 = SystemClock.elapsedRealtime()
            val r = director.direct(text)
            val ms = SystemClock.elapsedRealtime() - t0
            all += r.utterances
            if (r.raw.isNotEmpty()) File(outDir, "director_raw_p$page.txt").writeText(r.raw)
            section("director").put(JSONObject().put("page", page).put("source", r.source)
                .put("valid_json", r.validJson).put("ms", ms).put("utterances", r.utterances.size))
            say("Director p$page: ${r.source}, ${r.utterances.size} lines, ${ms / 1000.0}s, JSON ok=${r.validJson}")
        }
        script = all
        val json = JSONArray().apply { all.forEach { put(it.toJson()) } }
        File(outDir, "script.json").writeText(json.toString(2))
        scriptPreview.value = all.joinToString("\n") { "[${it.lang}/${it.style}/${it.pauseAfterMs}ms] ${it.text}" }
    }

    // ---- Stages 6 + 7: voices and mix ----

    suspend fun refreshVoices() {
        if (!tts.awaitReady()) { say("System TTS failed to start"); return }
        withContext(Dispatchers.Main) {
            urduVoices.clear(); urduVoices += tts.voices(setOf("ur"))
            hindiVoices.clear(); hindiVoices += tts.voices(setOf("hi"))
            arabicVoices.clear(); arabicVoices += tts.voices(setOf("ar"))
            if (urduVoice.value == null) urduVoice.value = urduVoices.firstOrNull { !it.isNetworkConnectionRequired }
            if (arabicVoice.value == null) arabicVoice.value = arabicVoices.firstOrNull { !it.isNetworkConnectionRequired }
        }
        say("TTS engine ${tts.engineName}: ${urduVoices.size} Urdu, ${hindiVoices.size} Hindi, ${arabicVoices.size} Arabic voices")
        report.put("tts_voices", JSONObject()
            .put("engine", tts.engineName)
            .put("urdu", JSONArray(urduVoices.map { tts.describe(it) }))
            .put("hindi", JSONArray(hindiVoices.map { tts.describe(it) }))
            .put("arabic", JSONArray(arabicVoices.map { tts.describe(it) })))
    }

    fun reloadVoices() {
        viewModelScope.launch { refreshVoices() }
    }

    fun describe(v: Voice) = tts.describe(v)

    fun installVoiceDataIntent() = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)

    fun renderPerformance() = job("Render performance") {
        if (script.isEmpty()) error("Run the Director first")
        val out = File(outDir, "performance_${arabicMode.value.name.lowercase()}.wav")
        val stats = PerformanceRenderer(tts, File(ctx.cacheDir, "clips")).render(
            script, urduVoice.value, arabicVoice.value, arabicMode.value, out,
        ) { i, n -> busy.value = "Render performance ($i/$n)" }
        lastAudio.value = out
        val rtf = "%.2f".format(Locale.US, stats.realTimeFactor)
        say("Rendered ${stats.clips} clips (${stats.failed} failed): ${stats.audioMs / 1000}s audio in ${stats.synthMs / 1000}s, RTF $rtf")
        section("render").put(JSONObject().put("arabic_mode", arabicMode.value.name)
            .put("urdu_voice", urduVoice.value?.name).put("arabic_voice", arabicVoice.value?.name)
            .put("clips", stats.clips).put("failed", stats.failed)
            .put("audio_ms", stats.audioMs).put("synth_ms", stats.synthMs).put("rtf", rtf)
            .put("file", out.name))
    }

    fun prosodyDemo() = job("Prosody demo") {
        val line = "یہ سرمایہ گھر والوں کی اتنے عرصہ کی ضروریات کے علاوہ ہونا چاہئے۔"
        val demo = ProsodyMap.styles.map { style -> Utterance("narration", "ur", line, style, 1500) }
        val out = File(outDir, "prosody_demo.wav")
        val stats = PerformanceRenderer(tts, File(ctx.cacheDir, "clips"))
            .render(demo, urduVoice.value, null, ArabicMode.SKIP, out)
        lastAudio.value = out
        say("Prosody demo: the same sentence in ${ProsodyMap.styles.size} styles (${ProsodyMap.styles.joinToString()}), ${stats.audioMs / 1000}s")
    }

    fun play(file: File?) {
        val f = file ?: return
        player?.release()
        player = MediaPlayer().apply {
            setDataSource(f.absolutePath)
            prepare()
            start()
        }
    }

    fun stop() { player?.release(); player = null }

    // ---- Report ----

    private fun saveReport() {
        report.put("updated", stamp())
        report.put("settings", JSONObject().put("pages", pagesText.value)
            .put("lines_per_band", linesPerBand.value.toInt()).put("gpu", useGpu.value))
        File(outDir, "report.json").writeText(report.toString(2))
    }

    fun shareIntent(): Intent {
        saveReport()
        val files = outDir.listFiles()?.filter { it.isFile && (it.extension in setOf("json", "txt", "wav", "png")) } ?: emptyList()
        val uris = ArrayList<Uri>(files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", it) })
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    override fun onCleared() {
        stop(); gemma.close(); tts.shutdown()
    }
}
