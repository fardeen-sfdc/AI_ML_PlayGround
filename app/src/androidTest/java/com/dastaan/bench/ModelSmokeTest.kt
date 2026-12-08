package com.dastaan.bench

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.director.Director
import com.dastaan.bench.llm.GemmaEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs only when a .litertlm model was pushed to the app's files dir (done in CI). */
@RunWith(AndroidJUnit4::class)
class ModelSmokeTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun gemmaAnswersOnCpu() = runBlocking {
        val model = ctx.getExternalFilesDir(null)?.listFiles()?.firstOrNull { it.name.endsWith(".litertlm") }
        assumeTrue("no model pushed", model != null)
        val g = GemmaEngine(ctx)
        g.load(model!!.absolutePath, useGpu = false)
        Log.i("DastaanModel", "loaded ${model.name} in ${g.lastLoadMs} ms")

        val a = g.generate("Reply with only the number: what is 2 + 2?", maxChars = 200, timeoutMs = 300_000)
        Log.i("DastaanModel", "2+2 -> '${a.text}' (${a.ms} ms, ${a.stop})")
        assertTrue("answer should contain 4: ${a.text}", a.text.contains("4"))

        val t = g.generate("Translate this Urdu heading into English, reply with the translation only: حج کی استطاعت ہونا",
            maxChars = 300, timeoutMs = 300_000)
        Log.i("DastaanModel", "urdu -> '${t.text}' (${t.ms} ms, ${t.stop})")

        // OCR: two printed Nastaliq lines from page 7 of the Hajj book
        val band = File(ctx.cacheDir, "band_p07.png")
        InstrumentationRegistry.getInstrumentation().context.assets.open("band_p07.png").use { i ->
            band.outputStream().use { i.copyTo(it) }
        }
        val o = g.generate(com.dastaan.bench.ocr.GemmaVisionOcr.PROMPT, band, maxChars = 1500, timeoutMs = 600_000)
        val gt = "دیگر شرائط کے علاوہ جو لوگ مکہ مکرمہ میں یا مکہ مکرمہ کے پاس نہیں رہتے ان پر حج فرض ہونے کے لئے استطاعت یعنی آنے جانے کا کرایہ اور حج کے"
        val cer = com.dastaan.bench.text.UrduText.cer(gt, o.text)
        Log.i("DastaanModel", "ocr -> '${o.text}' (${o.ms} ms, ${o.stop}) CER=${"%.3f".format(cer)}")

        val d = Director(g).direct("حج کی استطاعت ہونا\nیہ سرمایہ گھر والوں کی ضروریات کے علاوہ ہونا چاہئے۔")
        Log.i("DastaanModel", "director -> source=${d.source} lines=${d.utterances.size} raw='${d.raw.take(300)}' styles=${d.utterances.map { it.style }}")
        g.close()
    }
}
