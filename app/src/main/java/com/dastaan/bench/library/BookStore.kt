package com.dastaan.bench.library

import android.content.Context
import android.net.Uri
import com.dastaan.bench.director.Genre
import com.dastaan.bench.director.Utterance
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A book in the library. The PDF is copied into app storage so it never loses access. */
data class Book(
    val id: String,
    val title: String,
    val pageCount: Int,
    val startPage: Int,
    val genre: Genre,
    val headStart: Int,
    val createdAt: Long,
    val lastPage: Int,          // page being listened to, for resume
    val lastPositionMs: Long,   // position inside that page
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("pageCount", pageCount).put("startPage", startPage)
        .put("genre", genre.name).put("headStart", headStart).put("createdAt", createdAt)
        .put("lastPage", lastPage).put("lastPositionMs", lastPositionMs)

    companion object {
        fun fromJson(o: JSONObject) = Book(
            id = o.getString("id"),
            title = o.optString("title", "Book"),
            pageCount = o.optInt("pageCount"),
            startPage = o.optInt("startPage", 1),
            genre = runCatching { Genre.valueOf(o.optString("genre")) }.getOrDefault(Genre.GUIDE),
            headStart = o.optInt("headStart", 10),
            createdAt = o.optLong("createdAt"),
            lastPage = o.optInt("lastPage", o.optInt("startPage", 1)),
            lastPositionMs = o.optLong("lastPositionMs"),
        )
    }
}

/** A produced page: its text, script, audio and where each line starts in the audio. */
data class ReadyPage(
    val page: Int,
    val audio: File,
    val durationMs: Long,
    val utterances: List<Utterance>,
    val offsetsMs: List<Long>,
    val prepareMs: Long,
)

/** File-based store: books/<id>/book.json, book.pdf, pages/p_007.{txt,json,wav}. */
class BookStore(context: Context) {
    private val root = File(context.filesDir, "books").apply { mkdirs() }

    fun dir(id: String) = File(root, id)
    fun pdf(id: String) = File(dir(id), "book.pdf")
    private fun pagesDir(id: String) = File(dir(id), "pages").apply { mkdirs() }
    private fun name(page: Int) = "p_%04d".format(page)
    fun textFile(id: String, page: Int) = File(pagesDir(id), name(page) + ".txt")
    fun scriptFile(id: String, page: Int) = File(pagesDir(id), name(page) + ".json")
    fun audioFile(id: String, page: Int) = File(pagesDir(id), name(page) + ".wav")
    fun vocabFile(id: String) = File(dir(id), "vocab.json")

    fun list(): List<Book> = (root.listFiles() ?: emptyArray())
        .mapNotNull { d -> runCatching { Book.fromJson(JSONObject(File(d, "book.json").readText())) }.getOrNull() }
        .sortedByDescending { it.createdAt }

    fun get(id: String): Book? = runCatching { Book.fromJson(JSONObject(File(dir(id), "book.json").readText())) }.getOrNull()

    fun save(book: Book) {
        dir(book.id).mkdirs()
        val tmp = File(dir(book.id), "book.json.tmp")
        tmp.writeText(book.toJson().toString(2))
        tmp.renameTo(File(dir(book.id), "book.json"))
    }

    fun delete(id: String) { dir(id).deleteRecursively() }

    /** Forgets every prepared page (text, script, audio) so the book is read again with current settings. */
    fun clearPages(id: String) {
        File(dir(id), "pages").deleteRecursively()
        vocabFile(id).delete()
    }

    /** Copies the picked PDF into the library and creates the book. */
    fun add(context: Context, uri: Uri, title: String, pageCount: Int, startPage: Int, genre: Genre, headStart: Int): Book {
        val id = UUID.randomUUID().toString().take(8)
        dir(id).mkdirs()
        context.contentResolver.openInputStream(uri)!!.use { input -> pdf(id).outputStream().use { input.copyTo(it) } }
        val book = Book(id, title, pageCount, startPage, genre, headStart, System.currentTimeMillis(), startPage, 0)
        save(book)
        return book
    }

    fun isReady(id: String, page: Int) = scriptFile(id, page).exists() && audioFile(id, page).exists()

    fun readyPages(id: String): Set<Int> =
        (pagesDir(id).listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".json") }
            .mapNotNull { it.name.removePrefix("p_").removeSuffix(".json").toIntOrNull() }
            .filter { audioFile(id, it).exists() }
            .toSet()

    fun savePage(id: String, p: ReadyPage, ocrText: String) {
        textFile(id, p.page).writeText(ocrText)
        val o = JSONObject()
            .put("page", p.page).put("durationMs", p.durationMs).put("prepareMs", p.prepareMs)
            .put("offsets", JSONArray(p.offsetsMs))
            .put("utterances", JSONArray().apply { p.utterances.forEach { put(it.toJson()) } })
        // Written last, so a page only counts as ready once its audio exists.
        scriptFile(id, p.page).writeText(o.toString())
    }

    fun loadPage(id: String, page: Int): ReadyPage? = runCatching {
        val o = JSONObject(scriptFile(id, page).readText())
        val us = o.getJSONArray("utterances")
        val offs = o.getJSONArray("offsets")
        ReadyPage(
            page = page,
            audio = audioFile(id, page),
            durationMs = o.optLong("durationMs"),
            utterances = (0 until us.length()).map { i ->
                val u = us.getJSONObject(i)
                Utterance(u.optString("type"), u.optString("lang"), u.optString("text"), u.optString("style"), u.optInt("pause_after_ms"))
            },
            offsetsMs = (0 until offs.length()).map { offs.getLong(it) },
            prepareMs = o.optLong("prepareMs"),
        )
    }.getOrNull()
}
