package com.dastaan.bench.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.roundToInt

/** 16-bit PCM audio, mono or stereo. */
class Pcm(val sampleRate: Int, val channels: Int, val samples: ShortArray) {
    val durationMs: Long get() = samples.size * 1000L / (sampleRate.toLong() * channels)
}

/** Minimal WAV reader/writer and mixing helpers (stage 7, mix and master). */
object Wav {

    fun read(file: File): Pcm {
        val buf = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        require(buf.remaining() >= 12) { "Not a WAV file" }
        val riff = ByteArray(4).also { buf.get(it) }
        require(String(riff) == "RIFF") { "Not a RIFF file" }
        buf.int // size
        buf.position(12)
        var rate = 0; var ch = 0; var bits = 0
        var data: ShortArray? = null
        while (buf.remaining() >= 8) {
            val id = ByteArray(4).also { buf.get(it) }.let { String(it) }
            val size = buf.int
            val next = buf.position() + size + (size and 1)
            when (id) {
                "fmt " -> {
                    val format = buf.short.toInt()
                    ch = buf.short.toInt()
                    rate = buf.int
                    buf.int; buf.short
                    bits = buf.short.toInt()
                    require(format == 1 || format == -2) { "Only PCM WAV supported (format $format)" }
                }
                "data" -> {
                    val n = minOf(size, buf.remaining()) / 2
                    data = ShortArray(n) { buf.short }
                }
            }
            if (next > buf.limit()) break
            buf.position(next)
        }
        require(bits == 16) { "Only 16-bit WAV supported (got $bits)" }
        return Pcm(rate, ch, data ?: ShortArray(0))
    }

    fun write(file: File, pcm: Pcm) {
        val dataBytes = pcm.samples.size * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(pcm.channels.toShort())
            .putInt(pcm.sampleRate).putInt(pcm.sampleRate * pcm.channels * 2)
            .putShort((pcm.channels * 2).toShort()).putShort(16)
        buf.put("data".toByteArray()).putInt(dataBytes)
        for (s in pcm.samples) buf.putShort(s)
        file.writeBytes(buf.array())
    }

    /** Converts to mono at [targetRate] with linear interpolation. */
    fun conform(pcm: Pcm, targetRate: Int): ShortArray {
        val mono = if (pcm.channels == 1) pcm.samples else ShortArray(pcm.samples.size / pcm.channels) { i ->
            var sum = 0
            for (c in 0 until pcm.channels) sum += pcm.samples[i * pcm.channels + c]
            (sum / pcm.channels).toShort()
        }
        if (pcm.sampleRate == targetRate || mono.isEmpty()) return mono
        val ratio = pcm.sampleRate.toDouble() / targetRate
        val outLen = (mono.size / ratio).toInt()
        return ShortArray(outLen) { i ->
            val pos = i * ratio
            val i0 = pos.toInt().coerceAtMost(mono.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(mono.lastIndex)
            val f = pos - i0
            (mono[i0] * (1 - f) + mono[i1] * f).roundToInt().toShort()
        }
    }

    fun gain(samples: ShortArray, db: Float): ShortArray {
        if (db == 0f) return samples
        val g = 10.0.pow(db / 20.0)
        return ShortArray(samples.size) { (samples[it] * g).roundToInt().coerceIn(-32768, 32767).toShort() }
    }

    fun silence(ms: Int, rate: Int) = ShortArray((rate.toLong() * ms / 1000).toInt())

    /** Short fades at both ends so joined clips don't click. */
    fun fadeEdges(samples: ShortArray, rate: Int, ms: Int = 12): ShortArray {
        val n = minOf(samples.size / 2, rate * ms / 1000)
        if (n <= 1) return samples
        val out = samples.copyOf()
        for (i in 0 until n) {
            val f = i.toDouble() / n
            out[i] = (out[i] * f).roundToInt().toShort()
            out[out.size - 1 - i] = (out[out.size - 1 - i] * f).roundToInt().toShort()
        }
        return out
    }
}
