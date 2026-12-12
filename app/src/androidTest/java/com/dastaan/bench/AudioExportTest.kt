package com.dastaan.bench

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dastaan.bench.audio.AudioExport
import com.dastaan.bench.audio.Pcm
import com.dastaan.bench.audio.Wav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class AudioExportTest {
    @Test fun joinsPagesIntoOneM4a() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        // Two "pages": 1 s at 24 kHz and 1 s at 22.05 kHz (Matcha's rate), both mono.
        val a = File(dir, "pa.wav").also { Wav.write(it, Pcm(24_000, 1, ShortArray(24_000) { i -> (8000 * sin(i * 0.05)).toInt().toShort() })) }
        val b = File(dir, "pb.wav").also { Wav.write(it, Pcm(22_050, 1, ShortArray(22_050) { i -> (8000 * sin(i * 0.07)).toInt().toShort() })) }
        val out = File(dir, "book.m4a")
        var pagesDone = 0
        val ms = AudioExport.export(listOf(a, b), out) { pagesDone = it }
        assertEquals(2, pagesDone)
        assertTrue("length $ms", ms in 2_300L..2_500L)        // 1 s + 0.4 s gap + 1 s
        assertTrue(out.length() > 5_000)
        val ex = MediaExtractor().apply { setDataSource(out.absolutePath) }
        val f = ex.getTrackFormat(0)
        assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, f.getString(MediaFormat.KEY_MIME))
        val durMs = f.getLong(MediaFormat.KEY_DURATION) / 1000
        assertTrue("duration $durMs", durMs in 2_200L..2_600L)
        ex.release()
    }
}
