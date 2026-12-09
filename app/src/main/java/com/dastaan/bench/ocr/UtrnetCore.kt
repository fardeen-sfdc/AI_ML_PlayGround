package com.dastaan.bench.ocr

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The parts of the UTRNet reader that need no Android: line-image preparation, CTC decoding and box
 * filtering. They mirror the authors' Python code (End-To-End-Urdu-OCR-WebApp) step by step.
 */
object UtrnetCore {
    const val H = 32
    const val W = 400
    const val DET = 1280

    /** Grey levels (0..255, row by row) of one text line -> the 1x32x400 input UTRNet expects. */
    fun lineInput(gray: IntArray, w: Int, h: Int): FloatArray {
        // Flip left-right (the model reads right-to-left text as left-to-right).
        val flipped = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) flipped[y * w + x] = gray[y * w + (w - 1 - x)]
        val rw = min(W, ceil(H * w.toDouble() / h).toInt()).coerceAtLeast(1)
        val small = Resample.resize(flipped, w, h, rw, H, Resample.Filter.BICUBIC)
        val out = FloatArray(H * W)
        for (y in 0 until H) {
            for (x in 0 until W) {
                val v = small[y * rw + min(x, rw - 1)]   // right padding repeats the last column
                out[y * W + x] = (v / 255f - 0.5f) / 0.5f
            }
        }
        return out
    }

    /** Greedy CTC: best class per step, repeats collapsed, blanks (class 0) dropped. */
    fun ctcDecode(logits: FloatArray, steps: Int, classes: Int, chars: List<String>): String {
        val sb = StringBuilder()
        var prev = 0
        for (t in 0 until steps) {
            var best = 0
            var bv = Float.NEGATIVE_INFINITY
            val base = t * classes
            for (c in 0 until classes) { val v = logits[base + c]; if (v > bv) { bv = v; best = c } }
            if (best != 0 && best != prev && best < chars.size) sb.append(chars[best])
            prev = best
        }
        return sb.toString()
    }

    data class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val score: Float) {
        val area get() = max(0f, x1 - x0) * max(0f, y1 - y0)
    }

    /**
     * YOLOv8 output [5, n] (cx, cy, w, h, score), already flattened row by row -> line boxes in page
     * coordinates, top to bottom. [r], [padX], [padY] undo the letterbox.
     */
    fun boxes(out: FloatArray, n: Int, r: Float, padX: Float, padY: Float, conf: Float = 0.2f, iou: Float = 0.7f): List<Box> {
        val cand = ArrayList<Box>()
        for (i in 0 until n) {
            val s = out[4 * n + i]
            if (s <= conf) continue
            val cx = out[i]; val cy = out[n + i]; val bw = out[2 * n + i]; val bh = out[3 * n + i]
            cand += Box(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2, s)
        }
        cand.sortByDescending { it.score }
        val kept = ArrayList<Box>()
        for (b in cand) {
            val overlaps = kept.any { k ->
                val ix = max(0f, min(b.x1, k.x1) - max(b.x0, k.x0))
                val iy = max(0f, min(b.y1, k.y1) - max(b.y0, k.y0))
                val inter = ix * iy
                inter / (b.area + k.area - inter) > iou
            }
            if (!overlaps) kept += b
        }
        return kept.map { Box((it.x0 - padX) / r, (it.y0 - padY) / r, (it.x1 - padX) / r, (it.y1 - padY) / r, it.score) }
            .sortedBy { it.y0 }
    }

    /**
     * Drops small boxes that sit on the same height as a much wider line: notes written in the margin
     * or between lines, and duplicate detections. They would otherwise be read out mid-sentence.
     */
    fun dropMarginNotes(boxes: List<Box>): List<Box> = boxes.filter { b ->
        val w = b.x1 - b.x0; val h = b.y1 - b.y0
        boxes.none { o ->
            o !== b && (o.x1 - o.x0) >= 2 * w &&
                (minOf(b.y1, o.y1) - maxOf(b.y0, o.y0)) > 0.4f * h
        }
    }

    /** Lines that are mostly Latin letters or digits: website names, Telegram links, scan stamps. */
    fun isJunk(line: String): Boolean {
        val urdu = line.count { it in '\u0621'..'\u06D3' && it.isLetter() }
        val other = line.count { (it in 'a'..'z') || (it in 'A'..'Z') || (it in '0'..'9') }
        return urdu < 2 || urdu < 2 * other
    }

    /** Characters by class index; index 0 is the CTC blank. */
    fun charset(glyphFile: String): List<String> {
        val joined = glyphFile.lines().joinToString("")
        return listOf("") + (joined + " ").map { it.toString() }
    }
}
