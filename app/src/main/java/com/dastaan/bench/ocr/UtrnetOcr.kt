package com.dastaan.bench.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Urdu OCR built for printed Nastaliq: a YOLOv8 model finds the lines, UTRNet reads each one.
 * UTRNet and its line finder are by Abdur Rahman, Arjun Ghosh and Chetan Arora (IIT Delhi, ICDAR 2023),
 * licensed CC BY-NC 4.0. Both run on the phone's CPU with ONNX Runtime.
 */
class UtrnetOcr(private val context: Context) : OcrEngine, AutoCloseable {
    override val name = "UTRNet"

    private val env = OrtEnvironment.getEnvironment()
    private var detector: OrtSession? = null
    private var reader: OrtSession? = null
    private var chars: List<String> = emptyList()

    var lastLineCount = 0
        private set

    private fun asset(name: String): File {
        val f = File(context.filesDir, "ocr/$name")
        val size = context.assets.openFd("ocr/$name").use { it.length }
        if (!f.exists() || f.length() != size) {
            f.parentFile?.mkdirs()
            context.assets.open("ocr/$name").use { i -> f.outputStream().use { i.copyTo(it, 1 shl 20) } }
        }
        return f
    }

    @Synchronized
    fun load() {
        if (reader != null) return
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
        detector = env.createSession(asset("lines.onnx").absolutePath, opts)
        reader = env.createSession(asset("utrnet.onnx").absolutePath, opts)
        chars = UtrnetCore.charset(context.assets.open("ocr/glyphs.txt").bufferedReader().readText())
    }

    override suspend fun recognize(page: Bitmap): String {
        load()
        val lines = UtrnetCore.dropMarginNotes(findLines(page))
        lastLineCount = lines.size
        return lines.map { readLine(page, it) }.filterNot { UtrnetCore.isJunk(it) }.joinToString("\n").trim()
    }

    /** Line boxes, top to bottom, in page pixels. */
    fun findLines(page: Bitmap): List<UtrnetCore.Box> {
        val w = page.width; val h = page.height
        val r = min(UtrnetCore.DET.toFloat() / w, UtrnetCore.DET.toFloat() / h)
        val nw = (w * r).roundToInt(); val nh = (h * r).roundToInt()
        val padX = (UtrnetCore.DET - nw) / 2; val padY = (UtrnetCore.DET - nh) / 2
        val px = IntArray(w * h); page.getPixels(px, 0, w, 0, 0, w, h)
        val plane = UtrnetCore.DET * UtrnetCore.DET
        val input = FloatArray(3 * plane) { 114f / 255f }
        for (c in 0 until 3) {
            val shift = 16 - 8 * c   // R, G, B
            val ch = IntArray(w * h) { (px[it] shr shift) and 0xFF }
            val small = Resample.resize(ch, w, h, nw, nh, Resample.Filter.BILINEAR)
            for (y in 0 until nh) for (x in 0 until nw) {
                input[c * plane + (y + padY) * UtrnetCore.DET + x + padX] = small[y * nw + x] / 255f
            }
        }
        val det = detector!!
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, UtrnetCore.DET.toLong(), UtrnetCore.DET.toLong())).use { t ->
            det.run(mapOf(det.inputNames.first() to t)).use { res ->
                val out = res[0] as OnnxTensor
                val shape = out.info.shape            // [1, 5, n]
                val n = shape[2].toInt()
                val buf = out.floatBuffer; val arr = FloatArray(buf.remaining()); buf.get(arr)
                return UtrnetCore.boxes(arr, n, r, padX.toFloat(), padY.toFloat())
                    .filter { it.x1 - it.x0 > 8 && it.y1 - it.y0 > 8 }
            }
        }
    }

    fun readLine(page: Bitmap, b: UtrnetCore.Box): String {
        val x0 = max(0, b.x0.toInt()); val y0 = max(0, b.y0.toInt())
        val x1 = min(page.width, b.x1.toInt()); val y1 = min(page.height, b.y1.toInt())
        val w = x1 - x0; val h = y1 - y0
        if (w < 4 || h < 4) return ""
        val px = IntArray(w * h); page.getPixels(px, 0, w, x0, y0, w, h)
        val gray = IntArray(w * h) {
            val p = px[it]
            (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        }
        val input = UtrnetCore.lineInput(gray, w, h)
        val rd = reader!!
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 1, UtrnetCore.H.toLong(), UtrnetCore.W.toLong())).use { t ->
            rd.run(mapOf(rd.inputNames.first() to t)).use { res ->
                val out = res[0] as OnnxTensor
                val shape = out.info.shape            // [1, T, C]
                val buf = out.floatBuffer; val arr = FloatArray(buf.remaining()); buf.get(arr)
                return UtrnetCore.ctcDecode(arr, shape[1].toInt(), shape[2].toInt(), chars).trim()
            }
        }
    }

    override fun close() {
        detector?.close(); reader?.close(); detector = null; reader = null
    }
}
