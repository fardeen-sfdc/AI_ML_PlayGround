package com.dastaan.bench.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteOrder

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

        // Samples come page by page, each page followed by a short gap.
        var pageIdx = 0
        var cur = ShortArray(0)
        var pos = 0
        fun nextChunk(max: Int): ShortArray? {
            while (pos >= cur.size) {
                if (pageIdx >= pages.size) return null
                val mono = Wav.conform(Wav.read(pages[pageIdx]), RATE)
                cur = if (pageIdx < pages.lastIndex) mono + Wav.silence(PAGE_GAP_MS, RATE) else mono
                pos = 0
                pageIdx++
                onPage(pageIdx)
            }
            val n = minOf(max, cur.size - pos)
            return cur.copyOfRange(pos, pos + n).also { pos += n }
        }

        var samplesIn = 0L
        var inputDone = false
        var outputDone = false
        var idle = 0
        try {
            while (!outputDone) {
                var progressed = false
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!.order(ByteOrder.nativeOrder())
                        buf.clear()
                        val chunk = nextChunk(buf.capacity() / 2)
                        val pts = samplesIn * 1_000_000L / RATE
                        if (chunk == null) {
                            codec.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.asShortBuffer().put(chunk)
                            codec.queueInputBuffer(idx, 0, chunk.size * 2, pts, 0)
                            samplesIn += chunk.size
                        }
                        progressed = true
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat); muxer.start(); muxing = true; progressed = true
                    }
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxing) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        progressed = true
                    }
                }
                idle = if (progressed) 0 else idle + 1
                check(idle < 1_000) { "The audio encoder stopped responding" }   // about 20 s without progress
            }
        } finally {
            runCatching { codec.stop() }; codec.release()
            runCatching { if (muxing) muxer.stop() }; muxer.release()
        }
        return samplesIn * 1000L / RATE
    }
}
