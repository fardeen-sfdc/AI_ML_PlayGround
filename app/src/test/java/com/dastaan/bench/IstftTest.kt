package com.dastaan.bench

import com.dastaan.bench.tts.Istft
import org.junit.Assert.assertEquals
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Test

/** Expected values from numpy (irfft + Hann overlap-add, "same" padding) on the same made-up spectrum. */
class IstftTest {
    @Test fun matchesNumpy() {
        val bins = 513; val frames = 6
        val mag = FloatArray(bins * frames); val x = FloatArray(bins * frames); val y = FloatArray(bins * frames)
        for (k in 0 until bins) for (t in 0 until frames) {
            val m = 1.0 / (1 + k) + 0.01 * t; val ph = 0.1 * k * t + 0.05 * k
            mag[k * frames + t] = m.toFloat(); x[k * frames + t] = cos(ph).toFloat(); y[k * frames + t] = sin(ph).toFloat()
        }
        val a = Istft().run(mag, x, y, frames)
        assertEquals(1536, a.size)
        val idx = intArrayOf(0, 1, 100, 500, 767, 1000, 1200, 1535)
        val want = doubleArrayOf(0.000641587, 0.0006303716, 0.0005306249, 0.0006439915, 0.0006727094, 0.0006579025, 0.0006559065, 0.000859885)
        idx.forEachIndexed { i, n -> assertEquals("sample $n", want[i], a[n].toDouble(), 2e-6) }
        assertEquals(0.9722043939976068, a.sumOf { abs(it.toDouble()) }, 2e-3)
    }
}
