package com.dastaan.bench.director

import com.dastaan.bench.llm.GemmaEngine
import com.dastaan.bench.text.UrduText
import org.json.JSONArray
import org.json.JSONObject

/** One spoken line of the performance script. */
data class Utterance(
    val type: String,
    val lang: String,
    val text: String,
    val style: String,
    val pauseAfterMs: Int,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("type", type).put("lang", lang).put("text", text)
        .put("style", style).put("pause_after_ms", pauseAfterMs)
}

data class DirectorResult(
    val utterances: List<Utterance>,
    val source: String,        // "gemma" or "rules"
    val validJson: Boolean,
    val raw: String,
)

/** Stage 4: turns page text into a performance script. */
enum class Genre(val label: String) { GUIDE("Religious guide / non-fiction"), STORY("Story / drama") }

class Director(private val gemma: GemmaEngine?, private val genre: Genre = Genre.GUIDE) {

    /** Styles Gemma may choose for Urdu lines. A guide never gets dramatic emotions. */
    val allowed: List<String> get() = when (genre) {
        Genre.GUIDE -> listOf("respectful", "calm", "emphasis", "quiet_aside")
        Genre.STORY -> styles.filter { it != "reverent_recitation" }
    }


    val styles = listOf(
        "calm", "respectful", "reverent_recitation", "emphasis", "quiet_aside",
        "sad", "joyful", "angry", "fear", "suspense",
    )

    /**
     * The rules split the text into lines (fast, exact words). Gemma only labels each numbered line
     * with a style and pause, so it never has to retype the Urdu: short output, quick and robust.
     */
    suspend fun direct(text: String): DirectorResult {
        val base = rules(text)
        val engine = gemma
        if (engine == null || !engine.isLoaded || base.isEmpty()) return DirectorResult(base, "rules", true, "")
        val g = engine.generate(labelPrompt(base), maxChars = 40 * base.size + 200, timeoutMs = 240_000)
        val labels = parseLabels(g.text, base.size)
        if (labels.isEmpty()) {
            return DirectorResult(base, "rules (gemma gave no usable labels, stop=${g.stop})", false, g.text)
        }
        val merged = base.mapIndexed { i, u ->
            val l = labels[i + 1] ?: return@mapIndexed u
            applyLabel(u, l.first, l.second)
        }
        return DirectorResult(merged, "gemma labels ${labels.size}/${base.size} (${g.stop})", true, g.text)
    }

    /**
     * Guard rails on top of Gemma's choice: Arabic keeps its reverent style; Urdu never gets the
     * Arabic recitation style; headings and rulings are never quieter than emphasis.
     */
    fun applyLabel(u: Utterance, style: String, pause: Int?): Utterance {
        val p = pause ?: u.pauseAfterMs
        if (u.lang == "ar") return u.copy(pauseAfterMs = p)
        var s = if (style == "reverent_recitation" || style !in allowed) "respectful" else style
        if (u.type in setOf("heading", "ruling") && s in setOf("calm", "respectful", "quiet_aside")) s = "emphasis"
        return u.copy(style = s, pauseAfterMs = p)
    }

    private fun labelPrompt(lines: List<Utterance>) = buildString {
        appendLine("You are directing an Urdu audiobook. Choose how each numbered line should be spoken.")
        appendLine("Styles you may use: ${allowed.joinToString(", ")}.")
        if (genre == Genre.GUIDE) appendLine("This is religious guidance: respectful for normal lines, emphasis for headings and lines starting with مسئلہ, quiet_aside for references.")
        else appendLine("This is a story: pick the emotion of each line from the text.")
        appendLine("Reply with one line per number, in the form: number|style|pause_ms (pause 200 to 1500). Nothing else.")
        appendLine("Example: 1|emphasis|900")
        appendLine()
        lines.forEachIndexed { i, u -> appendLine("${i + 1}. ${u.text}") }
    }

    /** Parses lines like "3|respectful|500" (also tolerates ":" "," "-" and missing pause). */
    fun parseLabels(raw: String, count: Int): Map<Int, Pair<String, Int?>> {
        val re = Regex("""(\d+)\s*[.|:,\-]?\s*\|?\s*([a-z_]+)\s*(?:[|:,\-]\s*(\d+))?""")
        val out = linkedMapOf<Int, Pair<String, Int?>>()
        for (line in raw.lines()) {
            val m = re.find(line.trim().lowercase()) ?: continue
            val n = m.groupValues[1].toIntOrNull() ?: continue
            val style = m.groupValues[2]
            if (n !in 1..count || style !in styles || n in out) continue
            out[n] = style to m.groupValues[3].toIntOrNull()?.coerceIn(150, 2500)
        }
        return out
    }

    fun parse(raw: String): List<Utterance> {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return try {
            val arr = JSONArray(raw.substring(start, end + 1))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val t = o.optString("text").trim()
                if (t.isEmpty()) null else Utterance(
                    type = o.optString("type", "narration"),
                    lang = if (o.optString("lang") == "ar") "ar" else "ur",
                    text = t,
                    style = o.optString("style", "calm").let { if (it in styles) it else "calm" },
                    pauseAfterMs = o.optInt("pause_after_ms", 500).coerceIn(150, 2500),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Rule-based fallback, also the baseline to compare Gemma against. */
    fun rules(text: String): List<Utterance> {
        val out = mutableListOf<Utterance>()
        val lines = com.dastaan.bench.text.TextAssembly.assemble(text).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val citation = Regex("\\(([^)]{2,40})\\)\\s*$")
        for (line in lines) {
            if (UrduText.isArabicPassage(line)) {
                val m = citation.find(line)
                val body = if (m != null) line.substring(0, m.range.first).trim() else line
                out += Utterance("quote", "ar", body, "reverent_recitation", 1200)
                if (m != null) out += Utterance("citation", "ur", m.groupValues[1].replace(" و ", " اور "), "quiet_aside", 700)
                continue
            }
            val isRuling = line.startsWith("مسئلہ") || line.startsWith("مسئلة")
            if (com.dastaan.bench.text.TextAssembly.isHeadingMark(line)) {
                out += Utterance("heading", "ur", line.removePrefix("# ").trim(), "emphasis", 1000); continue
            }
            val isHeading = line.length < 40 && !line.contains('۔')
            if (isHeading) {
                out += Utterance("heading", "ur", line, "emphasis", 900); continue
            }
            val sentences = line.split(Regex("(?<=[۔؟!])")).map { it.trim() }.filter { it.isNotEmpty() }
            sentences.forEachIndexed { si, sentence ->
                // Breath-sized phrases, so the voice pauses where a reader would.
                val phrases = com.dastaan.bench.text.PhraseSplitter.split(sentence)
                phrases.forEachIndexed { pi, ph ->
                    val ruling = isRuling && si == 0 && pi == 0
                    val pause = when (ph.end) {
                        com.dastaan.bench.text.PhraseSplitter.Boundary.CLAUSE -> 280
                        com.dastaan.bench.text.PhraseSplitter.Boundary.SENTENCE -> 650
                        com.dastaan.bench.text.PhraseSplitter.Boundary.NONE ->
                            if (si == sentences.lastIndex && pi == phrases.lastIndex) 750 else 600
                    }
                    out += Utterance(
                        type = if (ruling) "ruling" else "narration",
                        lang = "ur",
                        text = ph.text,
                        style = if (ruling) "emphasis" else "respectful",
                        pauseAfterMs = pause,
                    )
                }
            }
        }
        return out
    }
}
