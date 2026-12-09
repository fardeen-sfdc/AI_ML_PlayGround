package com.dastaan.bench.tts

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Inverse STFT used by the Vocos vocoder head ("same" padding, periodic Hann window), so the
 * exported vocoder can stop at magnitude + phase and the phone does the last step. Matches
 * vocos.spectral_ops.ISTFT bit-for-bit up to float rounding.
 */
class Istft(private val nFft: Int = 1024, private val hop: Int = 256) {
    private val bins = nFft / 2 + 1
    private val window = DoubleArray(nFft) { 0.5 - 0.5 * cos(2 * PI * it / nFft) }
    private val levels = Integer.numberOfTrailingZeros(nFft)
    private val cosT = DoubleArray(nFft / 2) { cos(2 * PI * it / nFft) }
    private val sinT = DoubleArray(nFft / 2) { sin(2 * PI * it / nFft) }

    init { require(nFft == 1 shl levels) { "nFft must be a power of two" } }

    /** In-place inverse FFT (unnormalised), iterative radix-2. */
    private fun ifft(re: DoubleArray, im: DoubleArray) {
        val n = nFft
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2; val step = n / size
            for (start in 0 until n step size) {
                for (k in 0 until half) {
                    val c = cosT[k * step]; val s = sinT[k * step]       // e^{+i...} for the inverse
                    val a = start + k; val b = a + half
                    val tr = re[b] * c - im[b] * s
                    val ti = re[b] * s + im[b] * c
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
            }
            size *= 2
        }
    }

    /**
     * [mag], [x] (cos of phase) and [y] (sin of phase) are [bins x frames], row by row.
     * Returns frames * hop samples.
     */
    fun run(mag: FloatArray, x: FloatArray, y: FloatArray, frames: Int): FloatArray {
        val total = (frames - 1) * hop + nFft
        val out = DoubleArray(total)
        val env = DoubleArray(total)
        val re = DoubleArray(nFft); val im = DoubleArray(nFft)
        for (t in 0 until frames) {
            for (k in 0 until bins) {
                val m = mag[k * frames + t].toDouble()
                re[k] = m * x[k * frames + t]; im[k] = m * y[k * frames + t]
            }
            // irfft ignores the imaginary part of DC and Nyquist
            im[0] = 0.0; im[bins - 1] = 0.0
            for (k in 1 until bins - 1) { re[nFft - k] = re[k]; im[nFft - k] = -im[k] }
            ifft(re, im)
            val o = t * hop
            for (i in 0 until nFft) {
                out[o + i] += re[i] / nFft * window[i]
                env[o + i] += window[i] * window[i]
            }
        }
        val pad = (nFft - hop) / 2
        val n = total - 2 * pad
        return FloatArray(n) { i -> (out[i + pad] / maxOf(env[i + pad], 1e-11)).toFloat() }
    }
}
