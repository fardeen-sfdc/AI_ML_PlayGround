package com.dastaan.bench.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min

/**
 * Simple page layout: crop to the text area and cut it into bands of a few lines.
 * Small vision models see images at roughly 768 px, so a whole Nastaliq page is too small to read;
 * a band of 3-5 lines keeps letters large enough.
 */
object Layout {

    private fun luma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    private class Ink(val w: Int, val h: Int, val dark: BooleanArray) {
        fun at(x: Int, y: Int) = dark[y * w + x]
    }

    private fun ink(bmp: Bitmap): Ink {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        return Ink(w, h, BooleanArray(w * h) { luma(px[it]) < 140 })
    }

    /** Crops to the printed text, ignoring long thin rules (header lines) and blank half-pages. */
    fun cropToText(bmp: Bitmap, pad: Int = 24): Bitmap {
        val ink = ink(bmp)
        // A row belongs to a horizontal rule if it has one unbroken dark run longer than 20% of the width.
        // Text never does, so rules (and the blank half-page they sit on) are ignored.
        val ruleRow = BooleanArray(ink.h) { y ->
            var best = 0; var cur = 0
            for (x in 0 until ink.w) {
                if (ink.at(x, y)) { cur++; if (cur > best) best = cur } else cur = 0
            }
            best > ink.w * 0.2
        }
        var minX = ink.w; var maxX = -1; var minY = ink.h; var maxY = -1
        for (y in 0 until ink.h) {
            if (ruleRow[y]) continue
            for (x in 0 until ink.w) {
                if (ink.at(x, y)) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return bmp
        val r = Rect(max(0, minX - pad), max(0, minY - pad), min(ink.w, maxX + pad), min(ink.h, maxY + pad))
        return Bitmap.createBitmap(bmp, r.left, r.top, r.width(), r.height())
    }

    /** Cuts a text-area bitmap into bands of [linesPerBand] lines. */
    fun bands(text: Bitmap, linesPerBand: Int, maxBandHeight: Int = 900): List<Bitmap> {
        val ink = ink(text)
        val profile = IntArray(ink.h) { y -> (0 until ink.w).count { x -> ink.at(x, y) } }
        val threshold = max(2, (ink.w * 0.004).toInt())

        // Find text lines as runs of inked rows.
        val lines = mutableListOf<IntRange>()
        var start = -1
        for (y in 0 until ink.h) {
            val on = profile[y] > threshold
            if (on && start < 0) start = y
            if (!on && start >= 0) { lines += start until y; start = -1 }
        }
        if (start >= 0) lines += start until ink.h
        if (lines.isEmpty()) return listOf(text)

        // Merge slivers (dots, diacritics) into their neighbours.
        val median = lines.map { it.last - it.first + 1 }.sorted()[lines.size / 2]
        val merged = mutableListOf<IntRange>()
        for (l in lines) {
            val last = merged.lastOrNull()
            val small = (l.last - l.first + 1) < median * 0.45
            val gap = if (last == null) Int.MAX_VALUE else l.first - last.last
            if (last != null && (small || gap < median * 0.25)) {
                merged[merged.lastIndex] = last.first..l.last
            } else merged += l
        }

        // Group lines into bands, splitting any band taller than maxBandHeight.
        val out = mutableListOf<Bitmap>()
        merged.chunked(max(1, linesPerBand)).forEach { group ->
            var top = max(0, group.first().first - 10)
            val bottom = min(ink.h, group.last().last + 10)
            while (bottom - top > maxBandHeight) {
                // cut at the emptiest row in the lower part of the allowed window
                val from = top + maxBandHeight / 2
                val to = top + maxBandHeight
                val cut = (from until to).minByOrNull { profile[it] } ?: to
                out += Bitmap.createBitmap(text, 0, top, ink.w, cut - top)
                top = cut
            }
            out += Bitmap.createBitmap(text, 0, top, ink.w, bottom - top)
        }
        return out
    }

    /** Places a wide band on a white square canvas so the model's resize keeps the aspect ratio. */
    fun padToSquare(band: Bitmap): Bitmap {
        val side = max(band.width, band.height)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(band, ((side - band.width) / 2).toFloat(), ((side - band.height) / 2).toFloat(), null)
        return out
    }

    /** Downscales so the longest side is at most [maxSide] px. */
    fun fit(bmp: Bitmap, maxSide: Int): Bitmap {
        val longest = max(bmp.width, bmp.height)
        if (longest <= maxSide) return bmp
        val s = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true)
    }
}
