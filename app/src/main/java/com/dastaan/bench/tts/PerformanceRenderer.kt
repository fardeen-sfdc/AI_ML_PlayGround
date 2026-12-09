package com.dastaan.bench.tts

import android.os.SystemClock
import android.speech.tts.Voice
import com.dastaan.bench.audio.Pcm
import com.dastaan.bench.audio.Wav
import com.dastaan.bench.director.Utterance
import com.dastaan.bench.text.UrduText
import java.io.File
import java.util.Locale

enum class ArabicMode { ARABIC_VOICE, URDU_VOICE, SKIP }

data class RenderStats(
    val clips: Int,
    val failed: Int,
    val synthMs: Long,
    val audioMs: Long,
    /** Where each utterance starts in the output, in ms; -1 when it was skipped. Used for text highlighting. */
    val offsetsMs: List<Long> = emptyList(),
) {
    /** Seconds of compute per second of audio. Below 1.0 is faster than real time. */
    val realTimeFactor: Double get() = if (audioMs == 0L) 0.0 else synthMs.toDouble() / audioMs
}

/** Stages 6 + 7: voices every utterance with its prosody and joins them with the Director's pauses. */
class PerformanceRenderer(
    private val tts: SystemTts,
    private val workDir: File,
    /** When set, Urdu is spoken by the offline Matcha voice instead of the system voice. */
    private val matcha: MatchaTts? = null,
) {

    suspend fun render(
        script: List<Utterance>,
        urduVoice: Voice?,
        arabicVoice: Voice?,
        arabicMode: ArabicMode,
        out: File,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): RenderStats {
        workDir.mkdirs()
        val targetRate = 24_000
        val mix = ArrayList<ShortArray>()
        var synthMs = 0L
        var clips = 0
        var failed = 0
        val maxLen = (SystemTts.maxInputLength - 50).coerceAtLeast(200)
        val offsets = ArrayList<Long>()
        var samplesSoFar = 0L

        script.forEachIndexed { index, u ->
            onProgress(index, script.size)
            val isArabic = u.lang == "ar"
            if (isArabic && arabicMode == ArabicMode.SKIP) { offsets += -1L; return@forEachIndexed }
            offsets += samplesSoFar * 1000L / targetRate
            val useArabicVoice = isArabic && arabicMode == ArabicMode.ARABIC_VOICE
            val voice = if (useArabicVoice) arabicVoice else urduVoice
            val locale = if (useArabicVoice) Locale("ar") else Locale("ur", "PK")
            val p = ProsodyMap.of(u.style)
            val text = UrduText.expandHonorifics(u.text)

            val matcha = this.matcha
            val pieces = if (matcha != null && !useArabicVoice) UrduText.chunkForTts(text, 220) else UrduText.chunkForTts(text, maxLen)
            for (piece in pieces) {
                if (matcha != null && !useArabicVoice) {
                    val t0 = SystemClock.elapsedRealtime()
                    val raw = runCatching { matcha.synthesize(piece, lengthScale = 1f / p.rate) }.getOrNull()
                    synthMs += SystemClock.elapsedRealtime() - t0
                    if (raw == null || raw.isEmpty()) { failed++; continue }
                    val samples = Wav.fadeEdges(Wav.gain(Wav.conform(Pcm(matcha.sampleRate, 1, raw), targetRate), p.gainDb), targetRate)
                    mix += samples
                    samplesSoFar += samples.size
                    clips++
                    continue
                }
                val clip = File(workDir, "clip_${index}_${clips}.wav")
                val t0 = SystemClock.elapsedRealtime()
                val ok = tts.synthesize(piece, voice, locale, p, clip)
                synthMs += SystemClock.elapsedRealtime() - t0
                if (!ok || !clip.exists() || clip.length() < 100) { failed++; continue }
                val pcm = Wav.read(clip)
                val samples = Wav.fadeEdges(Wav.gain(Wav.conform(pcm, targetRate), p.gainDb), targetRate)
                mix += samples
                samplesSoFar += samples.size
                clips++
                clip.delete()
            }
            val pause = if (u.pauseAfterMs > 0) u.pauseAfterMs else p.pauseMs
            val gap = Wav.silence(pause, targetRate)
            mix += gap
            samplesSoFar += gap.size
        }
        onProgress(script.size, script.size)

        val total = ShortArray(mix.sumOf { it.size })
        var pos = 0
        for (part in mix) { part.copyInto(total, pos); pos += part.size }
        val pcm = Pcm(targetRate, 1, total)
        Wav.write(out, pcm)
        return RenderStats(clips, failed, synthMs, pcm.durationMs, offsets)
    }
}
