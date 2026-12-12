package com.dastaan.bench.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/**
 * Joins page recordings into one M4A (AAC, mono, 24 kHz, 64 kbps): about 0.5 MB per minute, so a
 * whole book fits on a phone and plays in any music app.
 */
object AudioExport {
    const val RATE = 24_000

    /** Gap between pages, so they do not run into each other. */
    private const val PAGE_GAP_MS = 400

    fun export(pages: List<File>, out: File, onPage: (done: Int) -> Unit = {}): Long {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        out.delete()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxing = false
        val info = MediaCodec.BufferInfo()
        var samplesIn = 0L

        fun drain(endOfStream: Boolean) {
            while (true) {
                val idx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
                when {
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat); muxer.start(); muxing = true
                    }
                    idx >= 0 -> {
                        val buf = codec.getOutputBuffer(idx)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxing) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        codec.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        fun feed(samples: ShortArray, last: Boolean) {
            var pos = 0
            while (pos < samples.size || last) {
                val idx = codec.dequeueInputBuffer(10_000)
                if (idx < 0) { drain(false); continue }
                val buf = codec.getInputBuffer(idx)!!
                buf.clear()
                val n = minOf(samples.size - pos, buf.capacity() / 2)
                for (i in 0 until n) buf.putShort(samples[pos + i])
                val pts = samplesIn * 1_000_000L / RATE
                pos += n; samplesIn += n
                val eos = last && pos >= samples.size
                codec.queueInputBuffer(idx, 0, n * 2, pts, if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                drain(false)
                if (eos) break
            }
        }

        try {
            pages.forEachIndexed { i, f ->
                val pcm = Wav.read(f)
                val mono = Wav.conform(pcm, RATE)
                val isLast = i == pages.lastIndex
                feed(if (isLast) mono else mono + Wav.silence(PAGE_GAP_MS, RATE), isLast)
                onPage(i + 1)
            }
            if (pages.isEmpty()) feed(Wav.silence(100, RATE), true)
            drain(true)
        } finally {
            runCatching { codec.stop() }; codec.release()
            runCatching { if (muxing) muxer.stop() }; muxer.release()
        }
        return samplesIn * 1000L / RATE
    }
}
