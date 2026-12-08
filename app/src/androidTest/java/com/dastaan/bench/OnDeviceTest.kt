package com.dastaan.bench

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.audio.Wav
import com.dastaan.bench.director.Director
import com.dastaan.bench.ocr.Layout
import com.dastaan.bench.pdf.PageRenderer
import com.dastaan.bench.tts.ArabicMode
import com.dastaan.bench.tts.PerformanceRenderer
import com.dastaan.bench.tts.SystemTts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs on a device/emulator: page rendering, cropping, banding, director, TTS rendering and mixing. */
@RunWith(AndroidJUnit4::class)
class OnDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    /** Builds a two-up page like the Hajj book: a blank left half with a rule, text on the right half. */
    private fun makePdf(lines: Int): File {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, 1).create())
        val c = page.canvas
        val rule = Paint().apply { color = Color.BLACK; strokeWidth = 3f }
        c.drawLine(50f, 40f, 400f, 40f, rule)
        c.drawLine(450f, 40f, 800f, 40f, rule)
        val text = Paint().apply { color = Color.BLACK; textSize = 16f; isAntiAlias = true }
        for (i in 0 until lines) {
            c.drawText("یہ سرمایہ گھر والوں کی ضروریات کے علاوہ ہونا چاہئے ${i + 1}", 460f, 90f + i * 40f, text)
        }
        doc.finishPage(page)
        val f = File(ctx.cacheDir, "test.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    @Test fun renderCropAndBand() {
        val pdf = makePdf(10)
        val r = PageRenderer(ctx)
        val uri = Uri.fromFile(pdf)
        assertEquals(1, r.pageCount(uri))
        val bmp = r.render(uri, 1, dpi = 200)
        val crop = Layout.cropToText(bmp)
        // The crop must drop the blank left half (it only has a rule line).
        assertTrue("crop width ${crop.width} of ${bmp.width}", crop.width < bmp.width * 0.6)
        val bands = Layout.bands(crop, 4)
        assertEquals("10 lines in bands of 4", 3, bands.size)
        val sq = Layout.fit(Layout.padToSquare(bands[0]), 1024)
        assertEquals(sq.width, sq.height)
        assertTrue(sq.width <= 1024)
    }

    @Test fun ttsRendersAndMixes() = runBlocking {
        val tts = SystemTts(ctx)
        assertTrue("TTS engine starts", tts.awaitReady())
        val script = Director(null).rules("حج کی استطاعت ہونا\nیہ سرمایہ گھر والوں کی ضروریات کے علاوہ ہونا چاہئے۔")
        val out = File(ctx.cacheDir, "perf.wav")
        val stats = PerformanceRenderer(tts, File(ctx.cacheDir, "clips")).render(script, null, null, ArabicMode.SKIP, out)
        tts.shutdown()
        android.util.Log.i("DastaanTest", "clips=${stats.clips} failed=${stats.failed} audioMs=${stats.audioMs} rtf=${stats.realTimeFactor}")
        assertTrue(out.exists())
        val pcm = Wav.read(out)
        assertEquals(24000, pcm.sampleRate)
        // Pauses alone are > 1 s, so the mix must be longer than that even if a voice is missing.
        assertTrue(pcm.durationMs > 1000)
    }
}
