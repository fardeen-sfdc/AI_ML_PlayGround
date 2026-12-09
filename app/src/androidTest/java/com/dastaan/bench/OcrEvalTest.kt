package com.dastaan.bench

import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.director.Director
import com.dastaan.bench.engine.BookEngine
import com.dastaan.bench.text.WordMerge
import com.dastaan.bench.llm.GemmaEngine
import com.dastaan.bench.ocr.GemmaVisionOcr
import com.dastaan.bench.text.TextAssembly
import com.dastaan.bench.text.UrduText
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Full-page OCR accuracy on page 7 at 4/2/1 lines per band, with whatever .litertlm model CI pushed. */
@RunWith(AndroidJUnit4::class)
class OcrEvalTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val testAssets = InstrumentationRegistry.getInstrumentation().context.assets

    @Test fun page7Accuracy() = runBlocking {
        val model = ctx.getExternalFilesDir(null)?.listFiles()?.firstOrNull { it.name.endsWith(".litertlm") }
        assumeTrue("no model pushed", model != null)
        val page = testAssets.open("page_007.png").use { BitmapFactory.decodeStream(it) }
        val gt = ctx.assets.open("gt/page_007.txt").bufferedReader().readText()
        val g = GemmaEngine(ctx)
        g.load(model!!.absolutePath, useGpu = false)
        Log.i("DastaanOcr", "model ${model.name} loaded in ${g.lastLoadMs} ms")
        val arg = InstrumentationRegistry.getArguments().getString("lines")
        val sweep = arg?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: listOf(4, 2, 1)
        for (n in sweep) {
            val understand = InstrumentationRegistry.getArguments().getString("mode") == "understand"
            val ocr = GemmaVisionOcr(g, n, File(ctx.cacheDir, "bands$n"), understand = understand, title = "حج کے مسائل",
                maxBands = InstrumentationRegistry.getArguments().getString("bands")?.toIntOrNull() ?: Int.MAX_VALUE)
            val t0 = System.currentTimeMillis()
            val text = ocr.recognize(page)
            val ms = System.currentTimeMillis() - t0
            val cer = UrduText.cer(gt, text)
            Log.i("DastaanOcr", "partial CER (against the matching stretch) = ${"%.3f".format(UrduText.cerPartial(gt, text))}")
            val (hit, total) = UrduText.wordHits(gt, text)
            Log.i("DastaanOcr", "understand=$understand lines=$n bands=${ocr.lastBandCount} ms=$ms CER=${"%.3f".format(cer)} words=$hit/$total stops=${ocr.lastStops}")
            text.lines().forEach { Log.i("DastaanOcr", "  | $it") }
            if (n == 2 && InstrumentationRegistry.getArguments().getString("proof") == "1") {
                val g2 = g.generate(BookEngine.proofPrompt(text, "حج کے مسائل"), maxChars = text.length * 2 + 300, timeoutMs = 900_000)
                val r = WordMerge.merge(text, g2.text)
                val after = r.text
                Log.i("DastaanOcr", "proofread ms=${g2.ms} stop=${g2.stop} changed=${r.changed} rejected=${r.rejected} CER ${"%.3f".format(cer)} -> ${"%.3f".format(UrduText.cer(gt, after))}")
                g2.text.lines().forEach { Log.i("DastaanOcr", "  P| $it") }
                Director(null).rules(after).forEach { Log.i("DastaanOcr", "  > [${it.type}/${it.pauseAfterMs}] ${it.text}") }
            }
            if (n == 1) {
                val s = Director(null).rules(text)
                Log.i("DastaanOcr", "assembled: " + TextAssembly.assemble(text).replace('\n', '¶'))
                s.forEach { Log.i("DastaanOcr", "  > [${it.type}/${it.style}] ${it.text}") }
            }
        }
    }
}
