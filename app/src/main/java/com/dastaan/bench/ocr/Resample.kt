package com.dastaan.bench.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Antialiased resize of one 8-bit channel, matching Pillow's Image.resize (horizontal pass, then
 * vertical, rounding to 8 bits in between). UTRNet and its line finder were trained on Pillow resizes,
 * so the phone must shrink images the same way.
 */
object Resample {
    enum class Filter(val support: Double) { BILINEAR(1.0), BICUBIC(2.0) }

    private fun kernel(f: Filter, x0: Double): Double {
        val x = abs(x0)
        return when (f) {
            Filter.BILINEAR -> if (x < 1.0) 1.0 - x else 0.0
            Filter.BICUBIC -> {
                val a = -0.5
                when {
                    x < 1.0 -> ((a + 2) * x - (a + 3)) * x * x + 1
                    x < 2.0 -> (((x - 5) * x + 8) * x - 4) * a
                    else -> 0.0
                }
            }
        }
    }

    private class Taps(val start: IntArray, val weights: Array<DoubleArray>)

    private fun taps(inSize: Int, outSize: Int, f: Filter): Taps {
        val scale = inSize.toDouble() / outSize
        val fs = max(scale, 1.0)
        val support = f.support * fs
        val start = IntArray(outSize)
        val weights = Array(outSize) { o ->
            val center = (o + 0.5) * scale
            val lo = max((center - support + 0.5).toInt(), 0)
            val hi = min((center + support + 0.5).toInt(), inSize)
            start[o] = lo
            val w = DoubleArray(hi - lo) { kernel(f, (it + lo - center + 0.5) / fs) }
            val s = w.sum()
            if (s != 0.0) for (i in w.indices) w[i] /= s
            w
        }
        return Taps(start, weights)
    }

    private fun clip8(v: Double): Int = v.roundToInt().coerceIn(0, 255)

    /** [src] holds w*h values 0..255, row by row. Returns ow*oh values. */
    fun resize(src: IntArray, w: Int, h: Int, ow: Int, oh: Int, f: Filter): IntArray {
        var cur = src
        var cw = w
        if (ow != w) {
            val t = taps(w, ow, f)
            val out = IntArray(ow * h)
            for (y in 0 until h) {
                val row = y * w
                for (o in 0 until ow) {
                    val ws = t.weights[o]; val s0 = t.start[o]
                    var acc = 0.0
                    for (k in ws.indices) acc += cur[row + s0 + k] * ws[k]
                    out[y * ow + o] = clip8(acc)
                }
            }
            cur = out; cw = ow
        }
        if (oh != h) {
            val t = taps(h, oh, f)
            val out = IntArray(cw * oh)
            for (o in 0 until oh) {
                val ws = t.weights[o]; val s0 = t.start[o]
                for (x in 0 until cw) {
                    var acc = 0.0
                    for (k in ws.indices) acc += cur[(s0 + k) * cw + x] * ws[k]
                    out[o * cw + x] = clip8(acc)
                }
            }
            cur = out
        }
        return cur
    }
}
