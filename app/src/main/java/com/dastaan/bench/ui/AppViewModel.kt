package com.dastaan.bench.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.tts.Voice
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.dastaan.bench.director.Genre
import com.dastaan.bench.engine.BookEngine
import com.dastaan.bench.engine.PlayerCommand
import com.dastaan.bench.engine.ProductionService
import com.dastaan.bench.library.Book
import com.dastaan.bench.pdf.PageRenderer
import com.dastaan.bench.player.PlaybackService
import com.dastaan.bench.tts.ArabicMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PickedPdf(val uri: Uri, val name: String, val pages: Int)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    val books = mutableStateListOf<Book>()
    val modelName = mutableStateOf<String?>(null)
    val importProgress = mutableStateOf<Float?>(null)
    val message = mutableStateOf<String?>(null)
    val urduVoices = mutableStateListOf<Voice>()
    val arabicVoices = mutableStateListOf<Voice>()
    val urduVoice = mutableStateOf<String?>(null)
    val matcha = mutableStateOf(true)
    val geminiKeySet = mutableStateOf(false)
    val geminiModel = mutableStateOf<String?>(null)
    val geminiModels = mutableStateOf<List<com.dastaan.bench.cloud.GeminiClient.Model>>(emptyList())
    val geminiStatus = mutableStateOf<String?>(null)
    val geminiVoice = mutableStateOf(false)
    /** Progress or result of the last audio download, shown on the Listen screen. */
    val exportStatus = mutableStateOf<String?>(null)
    val exporting = mutableStateOf(false)
    val geminiVoiceName = mutableStateOf("Charon")
    val geminiPersona = mutableStateOf("dada")
    val arabicVoice = mutableStateOf<String?>(null)
    val arabicMode = mutableStateOf(ArabicMode.ARABIC_VOICE)
    val proofread = mutableStateOf(false)
    private var controller: MediaController? = null

    init {
        BookEngine.init(app)
        refresh()
        viewModelScope.launch { loadVoices() }
    }

    fun refresh() {
        books.clear(); books += BookEngine.store.list()
        modelName.value = BookEngine.modelPath?.substringAfterLast('/')
        urduVoice.value = BookEngine.urduVoiceName
        matcha.value = BookEngine.useMatcha
        geminiKeySet.value = BookEngine.geminiKey != null
        geminiModel.value = BookEngine.geminiModel
        geminiVoice.value = BookEngine.useGeminiVoice
        geminiVoiceName.value = BookEngine.geminiVoiceName
        geminiPersona.value = BookEngine.geminiPersona
        arabicVoice.value = BookEngine.arabicVoiceName
        arabicMode.value = BookEngine.arabicMode
        proofread.value = BookEngine.proofread
    }

    suspend fun loadVoices() {
        if (!BookEngine.tts.awaitReady()) return
        val ur = BookEngine.tts.voices(setOf("ur")).filter { !it.isNetworkConnectionRequired }
        val ar = BookEngine.tts.voices(setOf("ar")).filter { !it.isNetworkConnectionRequired }
        withContext(Dispatchers.Main) {
            urduVoices.clear(); urduVoices += ur
            arabicVoices.clear(); arabicVoices += ar
            if (urduVoice.value == null) urduVoice.value = ur.firstOrNull()?.name
            if (arabicVoice.value == null) arabicVoice.value = ar.firstOrNull()?.name
        }
    }

    fun saveGeminiKey(key: String) {
        BookEngine.geminiKey = key.ifBlank { null }
        geminiKeySet.value = BookEngine.geminiKey != null
        geminiModel.value = null
        if (geminiKeySet.value) testGemini() else geminiStatus.value = "Key removed: pages are read offline by UTRNet."
    }

    fun testGemini() {
        val key = BookEngine.geminiKey ?: return
        geminiStatus.value = "Checking the key…"
        viewModelScope.launch {
            runCatching { com.dastaan.bench.cloud.GeminiClient(key).models() }
                .onSuccess { list ->
                    geminiModels.value = list.take(6)
                    if (list.none { it.id == BookEngine.geminiModel }) BookEngine.geminiModel = null
                    geminiModel.value = BookEngine.geminiModel
                    geminiStatus.value = if (list.isEmpty()) "The key works, but no Gemini text model is available to it."
                        else "Key works. " + (geminiModel.value?.let { "Pages will be read by $it first." } ?: "Pages are shared fairly across the free models.")
                    refreshUsage()
                }
                .onFailure { geminiStatus.value = "Key check failed: ${it.message}" }
        }
    }

    fun setGeminiModel(id: String?) {
        BookEngine.geminiModel = id; geminiModel.value = id
        geminiStatus.value = id?.let { "Pages will be read by $it first, then the others." } ?: "Pages are shared fairly across the free models."
    }

    /** Today's free-tier use per model, for Setup. */
    val geminiUsage = mutableStateOf<List<com.dastaan.bench.cloud.GeminiQuota.Usage>>(emptyList())
    fun refreshUsage() {
        val key = BookEngine.geminiKey ?: return
        viewModelScope.launch {
            val c = com.dastaan.bench.cloud.GeminiClient(key)
            val ids = runCatching { c.models().map { it.id } + c.speechModels() }.getOrDefault(emptyList())
            val skip = BookEngine.prefs.getStringSet("geminiNoFree", emptySet()) ?: emptySet()
            geminiUsage.value = BookEngine.quota.summary(ids.filter { it !in skip })
        }
    }

    fun setMatcha(on: Boolean) { matcha.value = on; BookEngine.useMatcha = on; if (on) setGeminiVoice(false) }
    fun setGeminiVoice(on: Boolean) { geminiVoice.value = on; BookEngine.useGeminiVoice = on }
    fun setGeminiVoiceName(n: String) { geminiVoiceName.value = n; BookEngine.geminiVoiceName = n; BookEngine.geminiVoiceOverride = true; setGeminiVoice(true) }
    fun setGeminiPersona(id: String) { geminiPersona.value = id; BookEngine.geminiPersona = id; setGeminiVoice(true) }
    fun setUrduVoice(name: String) { urduVoice.value = name; BookEngine.urduVoiceName = name }
    fun setArabicVoice(name: String) { arabicVoice.value = name; BookEngine.arabicVoiceName = name }
    fun setArabicMode(m: ArabicMode) { arabicMode.value = m; BookEngine.arabicMode = m }
    fun setProofread(on: Boolean) { proofread.value = on; BookEngine.proofread = on }

    fun importModel(uri: Uri) {
        if (importProgress.value != null) return
        importProgress.value = 0f
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val (name, size) = ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (c.moveToFirst()) (if (n >= 0) c.getString(n) else null) to (if (s >= 0) c.getLong(s) else -1L) else null to -1L
                } ?: (null to -1L)
                val fileName = name ?: "model.litertlm"
                require(fileName.endsWith(".litertlm")) { "Pick a .litertlm model file (e.g. gemma-4-E4B-it.litertlm)" }
                val dest = File(ctx.filesDir, "models/$fileName").apply { parentFile?.mkdirs() }
                ctx.contentResolver.openInputStream(uri)!!.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(1 shl 20)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (size > 0) importProgress.value = done.toFloat() / size
                        }
                    }
                }
                BookEngine.gemma.close()
                BookEngine.modelPath = dest.absolutePath
                withContext(Dispatchers.Main) { modelName.value = fileName; message.value = "Model ready: $fileName" }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) { message.value = t.message }
            } finally {
                importProgress.value = null
            }
        }
    }

    suspend fun inspectPdf(uri: Uri): PickedPdf = withContext(Dispatchers.IO) {
        val name = ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        } ?: "Book.pdf"
        PickedPdf(uri, name.removeSuffix(".pdf").removeSuffix(".PDF"), PageRenderer(ctx).pageCount(uri))
    }

    suspend fun addBook(pdf: PickedPdf, title: String, startPage: Int, genre: Genre, headStart: Int): Book =
        withContext(Dispatchers.IO) {
            BookEngine.store.add(ctx, pdf.uri, title.ifBlank { pdf.name }, pdf.pages, startPage, genre, headStart)
        }.also { refresh() }

    fun deleteBook(id: String) {
        if (BookEngine.listenBook.value == id) BookEngine.stopProducing()
        BookEngine.store.delete(id); refresh()
    }

    /** Opens a book for listening: starts reading ahead and connects the player. */
    fun open(bookId: String) {
        BookEngine.listenBook.value = bookId
        ProductionService.start(ctx, bookId)
        if (controller == null) {
            val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
            val future = MediaController.Builder(ctx, token).buildAsync()
            future.addListener({ controller = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(ctx))
        }
    }

    /** Re-reads the whole book with the current settings (keeps the listening position). */
    /** Page ranges as text: [1,2,3,7,8] -> "1–3, 7–8". */
    fun ranges(pages: List<Int>): String {
        if (pages.isEmpty()) return ""
        val out = ArrayList<String>(); var a = pages[0]; var b = a
        for (p in pages.drop(1)) { if (p == b + 1) b = p else { out += if (a == b) "$a" else "$a–$b"; a = p; b = p } }
        out += if (a == b) "$a" else "$a–$b"
        return out.joinToString(", ")
    }

    fun exportFileName(bookId: String): String {
        val book = BookEngine.store.get(bookId) ?: return "Dastaan.m4a"
        val pages = BookEngine.store.readyPages(bookId).sorted()
        val title = book.title.replace(Regex("[\\\\/:*?\"<>|#&']"), " ").trim().ifEmpty { "Dastaan" }
        val span = if (pages.isEmpty()) "" else " - pages ${pages.first()}-${pages.last()}"
        return "$title$span.m4a"
    }

    /** Joins every page voiced so far into one M4A and saves it where the user chose. */
    fun exportAudio(bookId: String, target: android.net.Uri) {
        if (exporting.value) return
        val ctx = getApplication<Application>()
        val pages = BookEngine.store.readyPages(bookId).sorted()
        if (pages.isEmpty()) { exportStatus.value = "No pages are voiced yet."; return }
        exporting.value = true
        exportStatus.value = "Preparing the download: 0 of ${pages.size} pages"
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val tmp = java.io.File(ctx.cacheDir, "export.m4a")
            runCatching {
                val ms = com.dastaan.bench.audio.AudioExport.export(pages.map { BookEngine.store.audioFile(bookId, it) }, tmp) { done ->
                    exportStatus.value = "Preparing the download: $done of ${pages.size} pages"
                }
                ctx.contentResolver.openOutputStream(target, "w")!!.use { o -> tmp.inputStream().use { it.copyTo(o, 1 shl 16) } }
                val mb = tmp.length() / 1_000_000.0
                "Saved pages ${ranges(pages)} · ${ms / 60_000} min ${(ms / 1000) % 60} s · ${"%.1f".format(mb)} MB"
            }.onSuccess { exportStatus.value = it }
                .onFailure { exportStatus.value = "Download failed: ${it.message}" }
            tmp.delete()
            exporting.value = false
        }
    }

    fun rereadBook(bookId: String) {
        BookEngine.stopProducing()
        command(PlayerCommand.Pause)
        BookEngine.store.clearPages(bookId)
        BookEngine.resetProduction(bookId)
        command(PlayerCommand.Reload)
        open(bookId)
    }

    fun resumeReading(bookId: String) = ProductionService.start(ctx, bookId)
    fun pauseReading() = BookEngine.stopProducing()

    fun command(c: PlayerCommand) { BookEngine.commands.tryEmit(c) }

    fun updateBook(book: Book) { BookEngine.store.save(book); refresh() }

    override fun onCleared() {
        controller?.release()
        super.onCleared()
    }
}
