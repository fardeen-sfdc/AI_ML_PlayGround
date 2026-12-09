package com.dastaan.bench

import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.director.Genre
import com.dastaan.bench.engine.BookEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** End to end: add a 3-page book, let the background reader prepare pages, check text + audio + offsets. */
@RunWith(AndroidJUnit4::class)
class ProducerTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun readsAheadAndSavesPlayablePages() = runBlocking {
        val model = ctx.getExternalFilesDir(null)?.listFiles()?.firstOrNull { it.name.endsWith(".litertlm") }
        assumeTrue("no model pushed", model != null)
        BookEngine.init(ctx)
        BookEngine.modelPath = model!!.absolutePath

        // A 3-page PDF made of the real page 7 scan.
        val img = InstrumentationRegistry.getInstrumentation().context.assets.open("page_007.png").use { BitmapFactory.decodeStream(it) }
        val doc = PdfDocument()
        repeat(3) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, i + 1).create())
            page.canvas.drawBitmap(img, null, Rect(0, 0, 842, 595), null)
            doc.finishPage(page)
        }
        val pdf = File(ctx.cacheDir, "hajj_test.pdf")
        pdf.outputStream().use { doc.writeTo(it) }
        doc.close()

        val book = BookEngine.store.add(ctx, Uri.fromFile(pdf), "حج و عمرہ کے ضروری مسائل", 3, 1, Genre.GUIDE, 2)
        BookEngine.startProducing(book.id)
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 30 * 60_000) {
            val p = BookEngine.production.value[book.id]
            Log.i("DastaanProducer", "ready=${p?.ready} stage=${p?.stage} running=${p?.running} error=${p?.error}")
            if (p != null && (p.ready.size >= 2 || (!p.running && p.stage != "Starting"))) break
            delay(10_000)
        }
        BookEngine.stopProducing()
        val p = BookEngine.production.value[book.id]
        assertTrue("error: ${p?.error}", p?.error == null)
        assertTrue("at least 2 pages ready, got ${p?.ready}", (p?.ready?.size ?: 0) >= 2)
        val page = BookEngine.store.loadPage(book.id, 1)!!
        Log.i("DastaanProducer", "page1 audio=${page.durationMs}ms prepare=${page.prepareMs}ms lines=${page.utterances.size} offsets=${page.offsetsMs}")
        page.utterances.forEach { Log.i("DastaanProducer", "  [${it.type}/${it.style}] ${it.text}") }
        Log.i("DastaanProducer", "avgPrepare=${p!!.avgPrepareMs} avgAudio=${p.avgAudioMs} suggestion=${BookEngine.suggestedHeadStart(p, 70)}")
        assertTrue(page.audio.exists() && page.durationMs > 5_000)
        assertTrue(page.utterances.size >= 4)
        assertTrue(page.offsetsMs.size == page.utterances.size)
    }
}
