package com.dastaan.bench.tts

/** Delivery settings that every TTS engine accepts. Starting values; tuned by ear in Phase 1. */
data class Prosody(val rate: Float, val pitch: Float, val pauseMs: Int, val gainDb: Float = 0f)

object ProsodyMap {
    private val map = mapOf(
        "calm" to Prosody(1.00f, 1.00f, 400),
        "respectful" to Prosody(0.95f, 0.98f, 500),
        "reverent_recitation" to Prosody(0.85f, 1.00f, 1200),
        "emphasis" to Prosody(0.92f, 1.04f, 700, 1f),
        "quiet_aside" to Prosody(1.05f, 0.96f, 500, -4f),
        "sad" to Prosody(0.85f, 0.95f, 900, -2f),
        "joyful" to Prosody(1.12f, 1.08f, 300, 1f),
        "angry" to Prosody(1.10f, 1.05f, 250, 3f),
        "fear" to Prosody(0.95f, 1.02f, 600, -5f),
        "suspense" to Prosody(0.90f, 0.97f, 1200, -2f),
        "solemn" to Prosody(0.88f, 0.96f, 850, -1f),
        "poetry" to Prosody(0.82f, 1.00f, 900),
    )

    fun of(style: String): Prosody = map[style] ?: map.getValue("calm")
    val styles: List<String> get() = map.keys.toList()
}
