package com.dastaan.bench

import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.ocr.UtrnetOcr
import com.dastaan.bench.text.UrduText
import com.dastaan.bench.text.WordSplit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The built-in Urdu reader on page 7 of the Hajj book, scored against the hand-typed text. */
@RunWith(AndroidJUnit4::class)
class UtrnetOcrTest {
    @Test fun readsPage7() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val page = inst.context.assets.open("page_007.png").use { BitmapFactory.decodeStream(it) }
        val gt = ctx.assets.open("gt/page_007.txt").bufferedReader().readText()
        val ocr = UtrnetOcr(ctx)
        val t0 = System.currentTimeMillis(); ocr.load(); val loadMs = System.currentTimeMillis() - t0
        val t1 = System.currentTimeMillis()
        val text = ocr.recognize(page)
        val ms = System.currentTimeMillis() - t1
        val split = WordSplit.split(text)
        val cer = UrduText.cer(gt, split)
        Log.i("DastaanTest", "UTRNet load=${loadMs}ms page=${ms}ms lines=${ocr.lastLineCount} CER=${"%.4f".format(cer)}")
        split.lines().forEach { Log.i("DastaanTest", "  | $it") }
        ocr.close()
        assertTrue("lines=${ocr.lastLineCount}", ocr.lastLineCount in 11..15)
        assertTrue("CER=$cer", cer < 0.03)
    }
}
