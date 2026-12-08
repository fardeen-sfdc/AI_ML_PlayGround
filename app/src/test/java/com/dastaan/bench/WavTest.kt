package com.dastaan.bench

import com.dastaan.bench.audio.Pcm
import com.dastaan.bench.audio.Wav
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class WavTest {
    @Test fun roundTrip() {
        val f = File.createTempFile("wavtest", ".wav")
        val pcm = Pcm(22050, 1, ShortArray(2205) { (it % 200 - 100).toShort() })
        Wav.write(f, pcm)
        val back = Wav.read(f)
        assertEquals(22050, back.sampleRate)
        assertEquals(1, back.channels)
        assertArrayEquals(pcm.samples, back.samples)
        assertEquals(100L, back.durationMs)
    }

    @Test fun resampleChangesLength() {
        val pcm = Pcm(48000, 2, ShortArray(48000 * 2))
        val out = Wav.conform(pcm, 24000)
        assertEquals(24000, out.size)
    }

    @Test fun silenceLength() {
        assertEquals(12000, Wav.silence(500, 24000).size)
    }
}
