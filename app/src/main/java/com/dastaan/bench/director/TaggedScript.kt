package com.dastaan.bench.director

import com.dastaan.bench.text.PhraseSplitter

/**
 * Turns Gemini's tagged lines ([NARRATION][sad] ...) into the spoken script: one utterance per
 * breath-sized phrase, with the tone mapped onto the app's voice styles.
 */
object TaggedScript {
    private val line = Regex("^\\s*\\[([A-Z]+)\\](?:\\s*\\[([a-zA-Z_]+)\\])?\\s*(.*)$")
    private val terminal = charArrayOf('۔', '؟', '!', '?', '.', '"', '”', '»', ':')

    data class Line(val tag: String, val tone: String, val text: String)

    fun parse(tagged: String): List<Line> = tagged.lines().mapNotNull { raw ->
        val s = raw.trim()
        if (s.isEmpty()) return@mapNotNull null
        val m = line.find(s)
        if (m != null) Line(m.groupValues[1].uppercase(), m.groupValues[2].lowercase(), m.groupValues[3].trim())
        else Line("NARRATION", "neutral", s)
    }.filter { it.text.isNotEmpty() && it.text != "[؟]" }

    /** Plain text of the page (for display and search). */
    fun plainText(tagged: String): String = parse(tagged).joinToString("\n") { it.text }

    fun style(tone: String, genre: Genre): String {
        val s = when (tone) {
            "sad" -> "sad"
            "joyful" -> "joyful"
            "urgent" -> "emphasis"
            "solemn" -> "solemn"
            "questioning" -> "calm"
            "respectful" -> "respectful"
            else -> if (genre == Genre.STORY) "calm" else "respectful"
        }
        // Guides stay dignified: no dramatic styles beyond sad/solemn.
        return if (genre == Genre.GUIDE && s == "joyful") "calm" else s
    }

    fun toUtterances(tagged: String, genre: Genre): List<Utterance> {
        val lines = parse(tagged)
        val out = ArrayList<Utterance>()
        lines.forEachIndexed { li, l ->
            val last = li == lines.lastIndex
            when (l.tag) {
                "HEADING" -> out += Utterance("heading", "ur", l.text, "emphasis", 900)
                "ARABIC" -> out += Utterance("quote", "ar", l.text, "reverent_recitation", 1000)
                "NOTE" -> out += Utterance("citation", "ur", l.text, "quiet_aside", 600)
                "POETRY" -> out += Utterance("poetry", "ur", l.text, "poetry", 900)
                else -> {
                    val type = if (l.tag == "QUOTE") "dialogue" else "narration"
                    val style = style(l.tone, genre)
                    val phrases = PhraseSplitter.split(l.text)
                    phrases.forEachIndexed { pi, ph ->
                        val end = pi == phrases.lastIndex
                        val pause = when {
                            // A sentence running onto the next page: hardly any pause.
                            end && last && l.text.trimEnd().lastOrNull() !in terminal.toList() -> 60
                            !end && ph.end == PhraseSplitter.Boundary.CLAUSE -> 280
                            !end -> 450
                            l.tone == "sad" || l.tone == "solemn" -> 850
                            else -> 650
                        }
                        out += Utterance(type, "ur", ph.text, style, pause)
                    }
                }
            }
        }
        return out
    }
}
