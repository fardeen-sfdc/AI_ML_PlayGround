package com.dastaan.bench

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.audio.Pcm
import com.dastaan.bench.audio.Wav
import com.dastaan.bench.director.Genre
import com.dastaan.bench.director.Utterance
import com.dastaan.bench.engine.BookEngine
import com.dastaan.bench.library.ReadyPage
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Seeds a demo library (one book with ready pages) so CI can screenshot the real screens. No model needed. */
@RunWith(AndroidJUnit4::class)
class UiSeedTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun seedDemoLibrary() {
        BookEngine.init(ctx)
        BookEngine.store.list().forEach { BookEngine.store.delete(it.id) }
        val doc = PdfDocument()
        repeat(12) { i ->
            val p = doc.startPage(PdfDocument.PageInfo.Builder(300, 400, i + 1).create())
            p.canvas.drawColor(Color.WHITE); doc.finishPage(p)
        }
        val pdf = File(ctx.cacheDir, "demo.pdf"); pdf.outputStream().use { doc.writeTo(it) }; doc.close()

        val lines = listOf(
            Utterance("heading", "ur", "حج کے فرض ہونے کی شرائط", "emphasis", 900),
            Utterance("heading", "ur", "حج کی استطاعت ہونا", "emphasis", 900),
            Utterance("narration", "ur", "دیگر شرائط کے علاوہ جو لوگ مکہ مکرمہ میں یا مکہ مکرمہ کے پاس نہیں رہتے ان پر حج فرض ہونے کے لئے استطاعت یعنی آنے جانے کا کرایہ اور حج کے دیگر اخراجات کے لئے سرمایہ ہونا چاہئے۔", "respectful", 700),
            Utterance("narration", "ur", "یہ سرمایہ گھر والوں کی اتنے عرصہ کی ضروریات کے علاوہ ہونا چاہئے۔", "respectful", 500),
        )
        val second = BookEngine.store.add(ctx, Uri.fromFile(pdf), "Kahaniyan", 12, 1, Genre.STORY, 10)
        for (page in 1..4) {
            val audio = BookEngine.store.audioFile(second.id, page)
            Wav.write(audio, Pcm(24_000, 1, Wav.silence(1000, 24_000)))
            BookEngine.store.savePage(second.id, ReadyPage(page, audio, 1000, lines.take(1), listOf(0), 40_000), "")
        }
        Thread.sleep(20)
        val book = BookEngine.store.add(ctx, Uri.fromFile(pdf), "حج و عمرہ کے ضروری مسائل", 12, 3, Genre.GUIDE, 3)
        for (page in 3..8) {
            val audio = BookEngine.store.audioFile(book.id, page)
            Wav.write(audio, Pcm(24_000, 1, Wav.silence(60_000, 24_000)))
            BookEngine.store.savePage(book.id, ReadyPage(page, audio, 60_000, lines, listOf(0, 4000, 8000, 30000), 41_000), "")
        }
        BookEngine.store.save(book.copy(lastPage = 4, lastPositionMs = 9_000))
    }
}
