package com.dastaan.bench.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Offline Urdu voice: Matcha-TTS Urdu (AhsanTalal/urdu-matcha-tts, Apache-2.0) makes a mel
 * spectrogram from Urdu letters, and the Vocos 22 kHz vocoder (BSC-LT/vocos-mel-22khz, Apache-2.0)
 * turns it into sound. Both run with ONNX Runtime on the CPU.
 */
class MatchaTts(private val context: Context) : AutoCloseable {
    val sampleRate = 22_050

    private val env = OrtEnvironment.getEnvironment()
    private var acoustic: OrtSession? = null
    private var vocoder: OrtSession? = null
    private var vocab: Map<Char, Long> = emptyMap()
    private var space = 0L
    private val istft = Istft()

    private fun asset(name: String): File {
        val f = File(context.filesDir, "tts/$name")
        val size = context.assets.openFd("tts/$name").use { it.length }
        if (!f.exists() || f.length() != size) {
            f.parentFile?.mkdirs()
            context.assets.open("tts/$name").use { i -> f.outputStream().use { i.copyTo(it, 1 shl 20) } }
        }
        return f
    }

    val isAvailable: Boolean get() = runCatching { context.assets.openFd("tts/matcha_tts.onnx").close(); true }.getOrDefault(false)

    @Synchronized
    fun load() {
        if (acoustic != null) return
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
        acoustic = env.createSession(asset("matcha_tts.onnx").absolutePath, opts)
        vocoder = env.createSession(asset("vocos.onnx").absolutePath, opts)
        val json = JSONObject(context.assets.open("tts/vocab.json").bufferedReader().readText())
        val m = HashMap<Char, Long>()
        for (k in json.keys()) if (k.length == 1) m[k[0]] = json.getLong(k)
        vocab = m
        space = m[' '] ?: 0L
    }

    /** Letter ids with a blank (0) between every letter, as the model was trained. */
    fun encode(text: String): LongArray {
        val ids = text.map { vocab[it] ?: space }
        val out = LongArray(ids.size * 2 + 1)
        ids.forEachIndexed { i, v -> out[i * 2 + 1] = v }
        return out
    }

    /** @param lengthScale above 1 speaks slower. Returns 16-bit samples at [sampleRate]. */
    fun synthesize(text: String, lengthScale: Float = 1f, temperature: Float = 0.667f): ShortArray {
        load()
        val ids = encode(text.trim())
        if (ids.size < 3) return ShortArray(0)
        val mel: FloatArray; val frames: Int
        val a = acoustic!!
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong())).use { x ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(ids.size.toLong())), longArrayOf(1)).use { xl ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(temperature, lengthScale)), longArrayOf(2)).use { sc ->
                    a.run(mapOf("x" to x, "x_lengths" to xl, "scales" to sc)).use { r ->
                        val t = r[0] as OnnxTensor
                        frames = t.info.shape[2].toInt()
                        val b = t.floatBuffer; mel = FloatArray(b.remaining()); b.get(mel)
                    }
                }
            }
        }
        return toPcm(vocode(mel, frames))
    }

    /** Mel [80 x frames] -> audio samples in -1..1. */
    fun vocode(mel: FloatArray, frames: Int): FloatArray {
        load()
        val v = vocoder!!
        OnnxTensor.createTensor(env, FloatBuffer.wrap(mel), longArrayOf(1, 80, frames.toLong())).use { m ->
            v.run(mapOf("mels" to m)).use { r ->
                fun arr(i: Int): FloatArray { val b = (r[i] as OnnxTensor).floatBuffer; val a = FloatArray(b.remaining()); b.get(a); return a }
                val n = (r[0] as OnnxTensor).info.shape[2].toInt()
                return istft.run(arr(0), arr(1), arr(2), n)
            }
        }
    }

    private fun toPcm(a: FloatArray): ShortArray {
        var peak = 0f
        for (v in a) if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
        val g = if (peak > 0.95f) 0.95f / peak else 1f
        return ShortArray(a.size) { (a[it] * g * 32767f).toInt().coerceIn(-32768, 32767).toShort() }
    }

    override fun close() { acoustic?.close(); vocoder?.close(); acoustic = null; vocoder = null }
}
