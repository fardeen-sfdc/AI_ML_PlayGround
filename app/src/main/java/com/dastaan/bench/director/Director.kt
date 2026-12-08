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
class Director(private val gemma: GemmaEngine?) {

    val styles = listOf(
        "calm", "respectful", "reverent_recitation", "emphasis", "quiet_aside",
        "sad", "joyful", "angry", "fear", "suspense",
    )

    suspend fun direct(text: String): DirectorResult {
        val engine = gemma
        if (engine == null || !engine.isLoaded) return DirectorResult(rules(text), "rules", true, "")
        val g = engine.generate(prompt(text), maxChars = 8000, timeoutMs = 240_000)
        val raw = g.text
        val parsed = parse(raw)
        return if (parsed.isNotEmpty()) DirectorResult(parsed, "gemma (${g.stop})", true, raw)
        else DirectorResult(rules(text), "rules (gemma output not valid JSON, stop=${g.stop})", false, raw)
    }

    private fun prompt(text: String) = """
        You are directing an Urdu audiobook. Split the TEXT below into spoken lines, in order.
        Reply with ONLY a JSON array. Each item has these keys:
        type: heading, narration, ruling, quote, translation, citation or dialogue
        lang: "ar" for an Arabic Quran or hadith passage, otherwise "ur"
        text: the exact words (write ﷺ as صلی اللہ علیہ وسلم)
        style: one of ${styles.joinToString(", ")}
        pause_after_ms: a number from 200 to 1500
        Religious guidance: respectful narration, emphasis for headings and مسئلہ, reverent_recitation for Arabic.
        Example: [{"type":"heading","lang":"ur","text":"حج کی استطاعت ہونا","style":"emphasis","pause_after_ms":900}]

        TEXT:
        $text
    """.trimIndent()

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
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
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
            val isHeading = line.length < 40 && !line.contains('۔')
            if (isHeading) {
                out += Utterance("heading", "ur", line, "emphasis", 900); continue
            }
            val sentences = line.split(Regex("(?<=۔)")).map { it.trim() }.filter { it.isNotEmpty() }
            sentences.forEachIndexed { i, s ->
                val ruling = isRuling && i == 0
                out += Utterance(
                    type = if (ruling) "ruling" else "narration",
                    lang = "ur",
                    text = s,
                    style = if (ruling) "emphasis" else "respectful",
                    pauseAfterMs = if (i == sentences.lastIndex) 700 else 450,
                )
            }
        }
        return out
    }
}
