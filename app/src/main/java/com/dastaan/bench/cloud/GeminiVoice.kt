package com.dastaan.bench.cloud

import com.dastaan.bench.director.TaggedScript

/**
 * How a page is spoken by Gemini TTS: a narrator persona (an elder telling the story, a teacher, or a
 * professional narrator) plus a per-line direction from the reading step's tone tags.
 *
 * Newer speech models (3.8+) take the verbatim text and a separate `speech_metadata.style` per line;
 * older ones take one prompt with the directions written in. [Speech] carries both.
 */
object GeminiVoice {

    data class Persona(val id: String, val label: String, val voice: String, val style: String)

    val personas = listOf(
        Persona(
            "dada", "Dada jaan · grandfather", "Algenib",
            "an elderly Urdu-speaking grandfather in his late seventies, sitting with his grandchildren in the evening and " +
                "telling them, from memory, about our elders and what happened in the past; warm, unhurried, casual and " +
                "affectionate, a slightly aged and gravelly voice, natural pauses as he remembers, never like a news reader",
        ),
        Persona(
            "nani", "Nani amma · grandmother", "Gacrux",
            "an elderly Urdu-speaking grandmother in her seventies, telling her grandchildren a true story from the old days " +
                "at bedtime; soft, warm, loving and unhurried, a mature aged voice, gentle pauses, never like a news reader",
        ),
        Persona(
            "ustad", "Buzurg ustad · elder teacher", "Sadaltager",
            "a kind, elderly Urdu teacher and scholar sitting with his students, narrating the lives of our elders so they " +
                "learn a lesson from them; calm, earnest and wise, slow and clear, emphasising the important words, " +
                "speaking to the listener personally rather than reading out",
        ),
        Persona(
            "narrator", "Professional narrator", "Charon",
            "a clear, respectful professional Urdu audiobook narrator",
        ),
    )

    fun persona(id: String?): Persona = personas.firstOrNull { it.id == id } ?: personas.first()

    private fun direction(tag: String, tone: String): String = when (tag) {
        "HEADING" -> "announce it clearly, then pause"
        "ARABIC" -> "recite this in proper Arabic, slowly and reverently"
        "POETRY" -> "recite this as Urdu poetry, with rhythm and feeling"
        "NOTE" -> "softly, as a side remark"
        else -> when (tone) {
            "sad" -> "sad and moved, slower"
            "solemn" -> "solemn and grave, slow"
            "joyful" -> "warm and happy"
            "urgent" -> "with urgency and emphasis"
            "questioning" -> "as a sincere question"
            "respectful" -> "respectful and warm"
            else -> "calm and natural"
        } + if (tag == "QUOTE") ", taking on the voice of the person speaking" else ""
    }

    /** One page, ready for either request style. */
    data class Speech(val lines: List<Pair<String, String>>, val legacyPrompt: String)

    fun speech(tagged: String, persona: Persona): Speech {
        val lines = TaggedScript.parse(tagged).map { l -> l.text to "Speak as ${persona.style}. For this line: ${direction(l.tag, l.tone)}." }
        val legacy = buildString {
            appendLine("Read this page of an Urdu book aloud, in natural Urdu, as ${persona.style}.")
            appendLine("Each line starts with a direction in parentheses: follow it, but never read the parentheses aloud.")
            appendLine("Read every word exactly as written, in order; add nothing.")
            appendLine()
            TaggedScript.parse(tagged).forEach { l -> append("(").append(direction(l.tag, l.tone)).append(") ").appendLine(l.text) }
        }
        return Speech(lines, legacy)
    }

    /** Fallback when the directed request gives no audio: the persona once, then the plain text. */
    fun plain(text: String, persona: Persona): Speech =
        Speech(listOf(text to "Speak as ${persona.style}."), "Read the following Urdu text aloud, in natural Urdu, as ${persona.style}:\n\n$text")

    // Kept for older callers and tests.
    fun prompt(tagged: String, title: String): String = speech(tagged, persona("narrator")).legacyPrompt
    fun plainPrompt(text: String): String = plain(text, persona("narrator")).legacyPrompt
}
