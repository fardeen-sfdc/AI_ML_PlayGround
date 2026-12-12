package com.dastaan.bench.cloud

import com.dastaan.bench.director.TaggedScript

/** Builds the Gemini TTS prompt for one page: a narrator brief plus every line with its direction. */
object GeminiVoice {
    val voices = listOf("Charon", "Kore", "Orus", "Aoede", "Fenrir", "Leda")

    private fun direction(tag: String, tone: String): String = when (tag) {
        "HEADING" -> "announce clearly, then pause"
        "ARABIC" -> "recite in proper Arabic, slowly and reverently"
        "POETRY" -> "recite as Urdu poetry, with rhythm and feeling"
        "NOTE" -> "softly, as a side note"
        else -> when (tone) {
            "sad" -> "sad, moved, slower"
            "solemn" -> "solemn and grave, slow"
            "joyful" -> "warm and happy"
            "urgent" -> "urgent, with emphasis"
            "questioning" -> "as a sincere question"
            "respectful" -> "respectful, warm"
            else -> "calm, natural"
        } + if (tag == "QUOTE") ", as the person speaking" else ""
    }

    /** Fallback when the directed prompt gives no audio: one short instruction, then the text. */
    fun plainPrompt(text: String): String =
        "Read the following Urdu text aloud, slowly and clearly, as a warm, respectful audiobook narrator:\n\n$text"

    fun prompt(tagged: String, title: String): String {
        val lines = TaggedScript.parse(tagged)
        return buildString {
            append("Read this page of the Urdu book")
            if (title.isNotBlank()) append(" \"").append(title).append("\"")
            appendLine(" aloud as an expressive audiobook narrator, in natural, clear Urdu pronunciation.")
            appendLine("Each line starts with a direction in parentheses: follow it, but never read the parentheses aloud.")
            appendLine("Read every word exactly as written, in order; add nothing. Pause naturally between sentences.")
            appendLine()
            lines.forEach { l -> append("(").append(direction(l.tag, l.tone)).append(") ").appendLine(l.text) }
        }
    }
}
