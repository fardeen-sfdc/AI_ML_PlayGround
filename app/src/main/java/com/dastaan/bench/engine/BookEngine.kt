package com.dastaan.bench.engine

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.speech.tts.Voice
import com.dastaan.bench.audio.Pcm
import com.dastaan.bench.audio.Wav
import com.dastaan.bench.director.Director
import com.dastaan.bench.director.TaggedScript
import com.dastaan.bench.cloud.GeminiClient
import com.dastaan.bench.cloud.GeminiReader
import com.dastaan.bench.cloud.GeminiQuota
import com.dastaan.bench.cloud.GeminiVoice
import com.dastaan.bench.director.Genre
import com.dastaan.bench.library.Book
import com.dastaan.bench.library.BookStore
import com.dastaan.bench.library.ReadyPage
import com.dastaan.bench.llm.GemmaEngine
import com.dastaan.bench.ocr.GemmaVisionOcr
import com.dastaan.bench.pdf.PageRenderer
import com.dastaan.bench.tts.ArabicMode
import com.dastaan.bench.tts.PerformanceRenderer
import com.dastaan.bench.tts.SystemTts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Live production status of one book. */
data class Production(
    val bookId: String,
    val ready: Set<Int> = emptySet(),
    val workingPage: Int? = null,
    val stage: String = "",
    val running: Boolean = false,
    val error: String? = null,
    val avgPrepareMs: Long = 0,     // time to prepare one page on this device
    val avgAudioMs: Long = 0,       // listening time of one page
)

/** What the player is doing, for the UI. */
data class Playback(
    val bookId: String? = null,
    val page: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val waiting: Boolean = false,   // caught up with production, waiting for the next page
    val speed: Float = 1f,
)

sealed interface PlayerCommand {
    data object Play : PlayerCommand
    data object Pause : PlayerCommand
    data class SeekBy(val ms: Long) : PlayerCommand
    data class Speed(val speed: Float) : PlayerCommand
    data class Jump(val page: Int) : PlayerCommand
    /** Reload the book's playlist (after its pages were re-read). */
    data object Reload : PlayerCommand
}

/**
 * The process-wide "listen while it reads" engine: one producer reads pages ahead of the listener
 * (OCR -> script -> voice) and saves each finished page; the playback service queues them as they appear.
 */
object BookEngine {
    private lateinit var app: Context
    lateinit var store: BookStore
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val gemma: GemmaEngine by lazy { GemmaEngine(app) }
    val ocrEngine: com.dastaan.bench.ocr.UtrnetOcr by lazy { com.dastaan.bench.ocr.UtrnetOcr(app) }
    val tts: SystemTts by lazy { SystemTts(app) }

    private val _production = MutableStateFlow<Map<String, Production>>(emptyMap())
    val production: StateFlow<Map<String, Production>> = _production.asStateFlow()

    val playback = MutableStateFlow(Playback())
    val listenBook = MutableStateFlow<String?>(null)
    val commands = MutableSharedFlow<PlayerCommand>(extraBufferCapacity = 16)

    private var job: Job? = null
    private var producing: String? = null

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        store = BookStore(app)
    }

    val prefs get() = app.getSharedPreferences("dastaan", 0)

    /** The imported Gemma model; falls back to the one imported in Labs. */
    var modelPath: String?
        get() = (prefs.getString("model", null)
            ?: app.getSharedPreferences("bench", 0).getString("model", null))?.takeIf { File(it).exists() }
        set(v) { prefs.edit().putString("model", v).apply() }

    var urduVoiceName: String?
        get() = prefs.getString("urduVoice", null)
        set(v) { prefs.edit().putString("urduVoice", v).apply() }
    var arabicVoiceName: String?
        get() = prefs.getString("arabicVoice", null)
        set(v) { prefs.edit().putString("arabicVoice", v).apply() }
    /** Gemma proof-reads each page (spelling + punctuation only; any rewrite is rejected). */
    var proofread: Boolean
        get() = prefs.getBoolean("proofread_extra", false)
        set(v) { prefs.edit().putBoolean("proofread_extra", v).apply() }

    /** Gemini API key (Google AI Studio). When set, pages are read online by Gemini. */
    var geminiKey: String?
        get() = prefs.getString("geminiKey", null)?.takeIf { it.isNotBlank() }
        set(v) { prefs.edit().putString("geminiKey", v?.trim()).remove("geminiModel").apply() }
    var geminiModel: String?
        get() = prefs.getString("geminiModel", null)
        set(v) { prefs.edit().putString("geminiModel", v).apply() }
    var geminiPagesPerRequest: Int
        get() = prefs.getInt("geminiBatch", 4)
        set(v) { prefs.edit().putInt("geminiBatch", v.coerceIn(1, 6)).apply() }

    /** Voice made online by Gemini TTS (needs the Gemini key). Overrides Matcha/system voices. */
    var useGeminiVoice: Boolean
        get() = prefs.getBoolean("geminiVoice", false)
        set(v) { prefs.edit().putBoolean("geminiVoice", v).apply() }
    var geminiVoiceName: String
        get() = prefs.getString("geminiVoiceName", "Charon")!!
        set(v) { prefs.edit().putString("geminiVoiceName", v).apply() }
    /** Narrator persona for the Gemini voice (default: Dada jaan, an elder telling the story). */
    var geminiPersona: String
        get() = prefs.getString("geminiPersona", "dada")!!
        set(v) { prefs.edit().putString("geminiPersona", v).putBoolean("geminiVoiceOverride", false).apply() }
    /** True when the user picked a specific voice instead of the persona's own. */
    var geminiVoiceOverride: Boolean
        get() = prefs.getBoolean("geminiVoiceOverride", false)
        set(v) { prefs.edit().putBoolean("geminiVoiceOverride", v).apply() }

    /** Urdu voice: the built-in Matcha voice (default) or the phone's system voice. */
    var useMatcha: Boolean
        get() = prefs.getBoolean("matchaVoice", true)
        set(v) { prefs.edit().putBoolean("matchaVoice", v).apply() }
    val matcha: com.dastaan.bench.tts.MatchaTts by lazy { com.dastaan.bench.tts.MatchaTts(app) }

    var arabicMode: ArabicMode
        get() = runCatching { ArabicMode.valueOf(prefs.getString("arabicMode", "ARABIC_VOICE")!!) }.getOrDefault(ArabicMode.ARABIC_VOICE)
        set(v) { prefs.edit().putString("arabicMode", v.name).apply() }

    fun productionOf(id: String): Production =
        _production.value[id] ?: Production(id, ready = store.readyPages(id))

    private fun update(id: String, f: (Production) -> Production) =
        _production.update { m -> m + (id to f(m[id] ?: Production(id, ready = store.readyPages(id)))) }

    val isProducing get() = job?.isActive == true

    fun resetProduction(id: String) = _production.update { it - id }

    fun startProducing(bookId: String) {
        if (job?.isActive == true && producing == bookId) return
        job?.cancel()
        producing = bookId
        // Mark as running before the coroutine starts, so observers never see a stale "stopped" state.
        update(bookId) { it.copy(running = true, error = null, stage = "Starting") }
        job = scope.launch { produce(bookId) }
    }

    fun stopProducing() {
        job?.cancel()
        producing?.let { id -> update(id) { it.copy(running = false, workingPage = null, stage = "Paused") } }
    }

    private fun pickVoice(voices: List<Voice>, name: String?): Voice? =
        voices.firstOrNull { it.name == name } ?: voices.firstOrNull { !it.isNetworkConnectionRequired }

    private suspend fun produce(bookId: String) {
        val book = store.get(bookId) ?: return
        update(bookId) { it.copy(running = true, error = null, stage = "Starting") }
        try {
            // Gemma is optional now: it only labels emotions in stories (and the optional extra proof-read).
            val wantGemma = modelPath != null && (book.genre == Genre.STORY || proofread)
            if (wantGemma && !gemma.isLoaded) {
                update(bookId) { it.copy(stage = "Loading Gemma") }
                runCatching { gemma.load(modelPath!!, useGpu = true) }
                    .recoverCatching { gemma.load(modelPath!!, useGpu = false) }
            }
            if (geminiKey == null) {
                update(bookId) { it.copy(stage = "Loading the Urdu reader") }
                ocrEngine.load()
            }
            if (!tts.awaitReady()) error("Text-to-speech engine did not start")
            val urdu = pickVoice(tts.voices(setOf("ur")), urduVoiceName)
            val arabic = pickVoice(tts.voices(setOf("ar")), arabicVoiceName)
            val renderer = PageRenderer(app)
            val pdf = Uri.fromFile(store.pdf(bookId))
            val prepareTimes = ArrayList<Long>()
            val audioTimes = ArrayList<Long>()
            store.readyPages(bookId).forEach { p -> store.loadPage(bookId, p)?.let { prepareTimes += it.prepareMs; audioTimes += it.durationMs } }

            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val ready = store.readyPages(bookId)
                val listening = playback.value.takeIf { it.bookId == bookId }?.page ?: book.lastPage
                val from = maxOf(book.startPage, listening)
                val next = (from..book.pageCount).firstOrNull { it !in ready }
                    ?: (book.startPage until from).firstOrNull { it !in ready }
                    ?: break
                val t0 = SystemClock.elapsedRealtime()

                val key = geminiKey
                var tagged: String? = null
                val (text, script) = if (key != null) {
                    update(bookId) { it.copy(workingPage = next, stage = "Gemini is reading page $next") }
                    val t = cloudPage(bookId, book, pdf, renderer, next, ready, key).also { tagged = it }
                    TaggedScript.plainText(t) to TaggedScript.toUtterances(t, book.genre)
                } else {
                    update(bookId) { it.copy(workingPage = next, stage = "Reading page $next") }
                    val bmp = renderer.render(pdf, next)
                    // UTRNet (built for printed Nastaliq) finds and reads every line.
                    val ocr = ocrEngine.recognize(bmp)
                    bmp.recycle()

                    // Separate words the reader ran together, using common words and the book's own words.
                    val vocab = loadVocab(bookId)
                    val bookWords = vocab.snapshot.filter { it.value >= 2 && it.key.length >= 3 }.keys
                    var text = com.dastaan.bench.text.WordSplit.split(ocr, bookWords)
                    // Pull misreadings towards words this book uses often (حرت → حضرت), never towards real words.
                    val lexicon = com.dastaan.bench.text.Lexicon.get(app)
                    text = com.dastaan.bench.text.BookCorrector.correct(text, vocab.snapshot) { it in lexicon }.text
                    if (proofread && gemma.isLoaded && text.isNotBlank()) {
                        update(bookId) { it.copy(stage = "Proof-reading page $next") }
                        val g = gemma.generate(proofPrompt(text, book.title), maxChars = text.length * 2 + 300, timeoutMs = 180_000)
                        // Each corrected word is judged on its own: kept if it still looks like the printed word.
                        if (g.text.isNotBlank()) text = com.dastaan.bench.text.WordMerge.merge(text, g.text).text
                    }
                    vocab.learn(text)
                    store.vocabFile(bookId).writeText(vocab.toJson())

                    update(bookId) { it.copy(stage = "Directing page $next") }
                    val director = Director(if (book.genre == Genre.STORY && gemma.isLoaded) gemma else null, book.genre)
                    text to director.direct(text).utterances

                }

                update(bookId) { it.copy(stage = "Voicing page $next") }
                val audio = store.audioFile(bookId, next)
                val (durationMs, offsets) = if (script.isEmpty()) {
                    Wav.write(audio, Pcm(24_000, 1, Wav.silence(600, 24_000)))
                    600L to emptyList()
                } else if (useGeminiVoice && key != null && tagged != null) {
                    update(bookId) { it.copy(stage = "Gemini is voicing page $next") }
                    val pcm = geminiSpeak(bookId, GeminiClient(key), tagged!!, book.title)
                    val samples = pcm + Wav.silence(500, 24_000)
                    Wav.write(audio, Pcm(24_000, 1, samples))
                    val ms = samples.size * 1000L / 24_000
                    // No timing from Gemini: place each line by its share of the text, for the highlight.
                    val total = script.sumOf { it.text.length }.coerceAtLeast(1)
                    var acc = 0
                    val offs = script.map { u -> (acc.toLong() * ms / total).also { acc += u.text.length } }
                    ms to offs
                } else {
                    val voice = if (useMatcha && matcha.isAvailable) matcha else null
                    val stats = PerformanceRenderer(tts, File(app.cacheDir, "clips"), voice)
                        .render(script, urdu, arabic, arabicMode, audio)
                    stats.audioMs to stats.offsetsMs
                }
                val prepareMs = SystemClock.elapsedRealtime() - t0
                store.savePage(bookId, ReadyPage(next, audio, durationMs, script, offsets, prepareMs), text)

                prepareTimes += prepareMs
                if (durationMs > 1000) audioTimes += durationMs
                update(bookId) {
                    it.copy(
                        ready = store.readyPages(bookId),
                        avgPrepareMs = prepareTimes.takeLast(8).average().toLong(),
                        avgAudioMs = if (audioTimes.isEmpty()) 0 else audioTimes.takeLast(8).average().toLong(),
                    )
                }
            }
            update(bookId) { it.copy(running = false, workingPage = null, stage = "All pages ready") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (d: GeminiClient.DailyLimit) {
            update(bookId) {
                it.copy(running = false, workingPage = null, stage = "Paused: Gemini's free daily limit is used up",
                    error = "Gemini's free daily limit is used up. It resets at 1:30 pm (India time); tap Continue after that.\n\n${d.message}")
            }
        } catch (t: Throwable) {
            update(bookId) { it.copy(running = false, workingPage = null, stage = "Stopped", error = t.message ?: t.toString()) }
        }
    }

    private fun geminiDir(bookId: String) = File(store.dir(bookId), "gemini").apply { mkdirs() }
    private fun geminiFile(bookId: String, page: Int) = File(geminiDir(bookId), "p_%04d.txt".format(page))

    /**
     * Tagged text of [page]. Reads a few pages per request (saves the daily request allowance) and
     * keeps Gemini's text on the tablet, so a page is never sent twice, even after Re-read.
     */
    private suspend fun cloudPage(bookId: String, book: Book, pdf: Uri, renderer: PageRenderer, page: Int, ready: Set<Int>, key: String): String {
        geminiFile(bookId, page).takeIf { it.exists() }?.let { return it.readText() }
        val client = GeminiClient(key)
        val batch = (page..book.pageCount).takeWhile { it - page < geminiPagesPerRequest }
            .takeWhile { it == page || (it !in ready && !geminiFile(bookId, it).exists()) }
        val jpegs = batch.map { p -> renderer.render(pdf, p).let { b -> GeminiReader.jpeg(b).also { b.recycle() } } }
        val prompt = GeminiReader.prompt(book.title, batch.first(), batch.size)
        val (reply, m) = askWithFallback(bookId, client, prompt, jpegs)
        val pages = GeminiReader.splitPages(reply.text, batch.first(), batch.size)
        pages.forEach { (p, t) -> geminiFile(bookId, p).writeText(t) }
        File(geminiDir(bookId), "usage.log").appendText("${System.currentTimeMillis()} $m pages=${batch.first()}-${batch.last()} in=${reply.inputTokens} out=${reply.outputTokens}\n")
        return pages[page] ?: if (batch.size > 1) {
            // Reply did not mark this page clearly: ask for it alone.
            val single = askWithFallback(bookId, client, GeminiReader.prompt(book.title, page, 1), listOf(jpegs.first())).first
            GeminiReader.splitPages(single.text, page, 1)[page].orEmpty().also { geminiFile(bookId, page).writeText(it) }
        } else ""
    }

    /**
     * Asks the chosen model; if Google says it is overloaded, tries the next best models. If every
     * model is busy, waits 2 minutes and tries again (for up to an hour) instead of stopping the book.
     */
    val quota: GeminiQuota by lazy { GeminiQuota(prefs) }
    // Old builds kept a permanent "no free tier" list that wrongly grew from per-minute refusals: drop it.
    private fun noFree(): Set<String> { prefs.edit().remove("geminiNoFree").remove("geminiExhausted").apply(); return emptySet() }
    private fun markNoFree(m: String, why: String) = quota.skipToday(m, "no free allowance today: $why")
    private fun errorLog(bookId: String, line: String) =
        runCatching { File(geminiDir(bookId), "errors.log").appendText("${java.util.Date()} $line\n") }

    /**
     * One request, spread fairly over the free models (see [GeminiQuota]). Busy models are skipped;
     * models at their daily limit are remembered until the reset; if every model is only busy, waits
     * 2 minutes and tries again. [attempt] performs the request with the given model.
     */
    private suspend fun <T> withModels(
        bookId: String, kind: String, models: suspend () -> List<String>, preferred: String?,
        attempt: suspend (String) -> T,
    ): Pair<T, String> {
        var round = 0
        val problems = LinkedHashMap<String, String>()
        while (true) {
            val all = runCatching { models() }.getOrDefault(emptyList())
            val order = quota.order(all, preferred, noFree())
            var busy = false
            for (m in order) {
                if (!quota.minuteOk(m)) { busy = true; continue }
                quota.record(m)
                try {
                    return attempt(m) to m
                } catch (e: GeminiClient.Busy) { busy = true; problems[m] = "busy"
                } catch (e: GeminiClient.DailyLimit) { quota.markFull(m); problems[m] = "daily limit reached"
                } catch (e: GeminiClient.NoFreeTier) { markNoFree(m, e.message ?: ""); problems[m] = "no free allowance today"
                } catch (e: GeminiClient.ApiError) {
                    problems[m] = "${e.code}: ${e.message}"; errorLog(bookId, "$kind $m ${e.code} ${e.message}")
                    if (e.code in setOf(400, 404)) quota.skipToday(m, "${e.code}: ${e.message}")
                    if (e.code !in setOf(200, 400, 404, 429, 500, 503)) throw e
                }
            }
            if (!busy) {
                val why = problems.entries.joinToString("; ") { "${it.key}: ${it.value}" }.ifEmpty { "no free $kind model is left today" }
                if (problems.values.any { it.startsWith("200") || it.startsWith("400") }) throw GeminiClient.ApiError(200, "Gemini could not do the $kind. $why")
                throw GeminiClient.DailyLimit("Gemini's free $kind allowance is used up for today. $why")
            }
            if (++round >= 30) throw GeminiClient.Busy("Gemini has been busy for an hour. Please try again later.")
            update(bookId) { it.copy(stage = "Gemini is busy · trying again in 2 minutes") }
            kotlinx.coroutines.delay(120_000)
        }
    }

    private suspend fun askWithFallback(bookId: String, client: GeminiClient, prompt: String, jpegs: List<ByteArray>): Pair<GeminiClient.Reply, String> =
        withModels(bookId, "reading", { client.models().map { it.id } }, geminiModel) { m ->
            update(bookId) { it.copy(stage = "Gemini ($m) is reading") }
            client.generate(m, prompt, jpegs)
        }

    /**
     * Voices one page. If a model returns no audio, the page is tried with a plainer prompt, and
     * then in two halves, before giving up; the reason is kept in the book's errors.log.
     */
    private suspend fun geminiSpeak(bookId: String, client: GeminiClient, tagged: String, title: String): ShortArray {
        val persona = GeminiVoice.persona(geminiPersona)
        val voice = geminiVoiceName.takeIf { geminiVoiceOverride } ?: persona.voice
        val voices = suspend { client.speechModels() }
        suspend fun say(speech: GeminiVoice.Speech, label: String): ShortArray =
            withModels(bookId, "voice", voices, null) { m ->
                update(bookId) { it.copy(stage = "Gemini ($m) is voicing$label") }
                client.speak(m, voice, speech)
            }.first
        val plainText = TaggedScript.plainText(tagged)
        return try {
            say(GeminiVoice.speech(tagged, persona), "")
        } catch (e: GeminiClient.ApiError) {
            errorLog(bookId, "voice directed request failed: ${e.message}")
            try {
                say(GeminiVoice.plain(plainText, persona), " (plain)")
            } catch (e2: GeminiClient.ApiError) {
                errorLog(bookId, "voice plain request failed: ${e2.message}")
                val lines = plainText.lines()
                val half = lines.size / 2
                if (half == 0) throw e2
                say(GeminiVoice.plain(lines.take(half).joinToString("\n"), persona), " (part 1)") +
                    Wav.silence(400, 24_000) +
                    say(GeminiVoice.plain(lines.drop(half).joinToString("\n"), persona), " (part 2)")
            }
        }
    }

    private fun loadVocab(bookId: String): com.dastaan.bench.text.BookVocabulary =
        runCatching { com.dastaan.bench.text.BookVocabulary.fromJson(store.vocabFile(bookId).readText()) }
            .getOrElse { com.dastaan.bench.text.BookVocabulary() }

    fun proofPrompt(text: String, title: String = "") = """
        You are an expert Urdu proof-reader. The text below was read by OCR from a printed page of an Urdu book${if (title.isNotBlank()) " titled \"$title\"" else ""}.
        OCR often misreads letters, so some words are wrong: a letter or dot is wrong (حج read as نج or جج),
        two words are joined (جو لوگ read as جلولگ), or one word is broken in two.
        Read each sentence, understand what it is saying, and replace every wrong word with the word the
        author must have printed there, so that the sentence makes sense.
        Rules:
        - keep the same lines, in the same order, with the same words where they are already right,
        - do not add new sentences, do not explain, do not rephrase or simplify, do not translate,
        - add Urdu punctuation where sentences end (۔) and where a reader would pause (،),
        - keep Arabic passages (Quran verses, duas) exactly as they are.
        Reply with the corrected text only.

        $text
    """.trimIndent()

    /**
     * Head start that keeps playback from ever catching up, from this device's measured speeds:
     * if preparing a page takes P and hearing it takes A (P > A), start after N * (1 - A / P) pages.
     */
    fun suggestedHeadStart(p: Production, pagesLeft: Int, speed: Float = 1f): Int? {
        if (p.avgPrepareMs <= 0 || p.avgAudioMs <= 0) return null
        val listen = p.avgAudioMs / speed
        if (p.avgPrepareMs <= listen) return 3
        return kotlin.math.ceil(pagesLeft * (1 - listen / p.avgPrepareMs)).toInt().coerceAtLeast(3)
    }
}
