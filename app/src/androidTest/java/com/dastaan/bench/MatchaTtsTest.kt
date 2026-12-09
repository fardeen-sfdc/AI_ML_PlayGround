package com.dastaan.bench

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.audio.Pcm
import com.dastaan.bench.audio.Wav
import com.dastaan.bench.tts.MatchaTts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class MatchaTtsTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun floats(name: String): FloatArray {
        val b = inst.context.assets.open(name).readBytes()
        val fb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(fb.remaining()).also { fb.get(it) }
    }

    /** The phone's vocoder + inverse STFT must reproduce the Python reference decode of the same mel. */
    @Test fun vocoderMatchesPython() {
        val tts = MatchaTts(inst.targetContext)
        val mel = floats("ref_mel_80x513.f32"); val ref = floats("ref_audio.f32")
        val a = tts.vocode(mel, 513)
        assertEquals(ref.size, a.size)
        var maxDiff = 0f
        for (i in a.indices) maxDiff = maxOf(maxDiff, kotlin.math.abs(a[i] - ref[i]))
        Log.i("DastaanTest", "Vocos on device vs Python: max diff $maxDiff")
        assertTrue("max diff $maxDiff", maxDiff < 0.01f)
    }

    @Test fun speaksUrdu() {
        val tts = MatchaTts(inst.targetContext)
        val t0 = System.currentTimeMillis()
        val s = tts.synthesize("کاشتکار کے لئے ہل، بیل یا ٹریکٹر وغیرہ بھی حج کے خرچہ کے علاوہ ہونا چاہئے۔")
        val ms = System.currentTimeMillis() - t0
        val sec = s.size / 22050.0
        val rms = kotlin.math.sqrt(s.sumOf { it.toDouble() * it } / s.size)
        Log.i("DastaanTest", "Matcha: ${"%.1f".format(sec)} s of audio in $ms ms, rms=${rms.toInt()}")
        Wav.write(File(inst.targetContext.cacheDir, "matcha_test.wav"), Pcm(22050, 1, s))
        assertTrue(sec in 2.0..15.0)
        assertTrue(rms > 300)
    }
}
