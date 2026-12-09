package com.dastaan.bench.engine

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.speech.tts.Voice
import com.dastaan.bench.audio.Pcm
import com.dastaan.bench.audio.Wav
import com.dastaan.bench.director.Director
import com.dastaan.bench.director.Genre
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

    private val prefs get() = app.getSharedPreferences("dastaan", 0)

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
            update(bookId) { it.copy(stage = "Loading the Urdu reader") }
            ocrEngine.load()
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
                val script = director.direct(text).utterances

                update(bookId) { it.copy(stage = "Voicing page $next") }
                val audio = store.audioFile(bookId, next)
                val (durationMs, offsets) = if (script.isEmpty()) {
                    Wav.write(audio, Pcm(24_000, 1, Wav.silence(600, 24_000)))
                    600L to emptyList()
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
        } catch (t: Throwable) {
            update(bookId) { it.copy(running = false, workingPage = null, stage = "Stopped", error = t.message ?: t.toString()) }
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
