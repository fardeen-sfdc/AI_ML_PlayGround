package com.dastaan.bench.text

/**
 * Splits long Urdu sentences into breath-sized phrases, so the voice pauses where a reader would,
 * even when the book (or OCR) left out the full stops.
 */
object PhraseSplitter {

    enum class Boundary { SENTENCE, CLAUSE, NONE }
    data class Phrase(val text: String, val end: Boundary)

    // Words that usually end an Urdu sentence (verb endings).
    private val sentenceEnders = setOf(
        "ہے", "ہیں", "تھا", "تھی", "تھے", "تھیں", "گا", "گی", "گے",
        "چاہئے", "چاہیے", "چاہیئے", "ہوں", "ہو", "جائے", "جائیں", "سکتا", "سکتی", "سکتے",
        "ہوگا", "ہوگی", "ہونگے", "گیا", "گئی", "گئے", "ہوگیا", "ہوگئی",
    )
    // Words that continue the sentence after a verb ending, so no full stop before them.
    private val continuers = setOf("کہ", "تو", "اور", "یا", "لیکن", "مگر", "جو", "جب", "اگر", "کیونکہ", "جبکہ", "بلکہ", "ورنہ", "تاکہ")
    // A breath before these when the phrase is already long enough.
    private val clauseStarters = setOf(
        "اور", "لیکن", "مگر", "کیونکہ", "جبکہ", "یعنی", "پھر", "بلکہ", "چنانچہ", "لہذا", "لہٰذا", "تاکہ", "تو", "ورنہ", "البتہ", "خواہ",
    )
    private val sentencePunct = setOf('۔', '؟', '!', '?', '.')
    private val clausePunct = setOf('،', ',', '؛', ';', ':')

    private fun bare(w: String) = w.trim { it in sentencePunct || it in clausePunct || it.isWhitespace() || it == '-' || it == '–' }

    fun split(text: String, minWords: Int = 5, maxWords: Int = 18): List<Phrase> {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val out = mutableListOf<Phrase>()
        val cur = mutableListOf<String>()

        fun flush(b: Boundary) {
            if (cur.isNotEmpty()) { out += Phrase(cur.joinToString(" "), b); cur.clear() }
        }

        for (i in words.indices) {
            val w = words[i]
            val next = words.getOrNull(i + 1)?.let { bare(it) }
            // A breath before a joining word once the phrase is long enough.
            if (cur.size >= minWords && bare(w) in clauseStarters) flush(Boundary.CLAUSE)
            // Hard cap: never run past maxWords + 4 words in one breath.
            if (cur.size >= maxWords + 4) flush(Boundary.CLAUSE)
            cur += w
            val last = w.lastOrNull()
            when {
                last != null && last in sentencePunct -> flush(Boundary.SENTENCE)
                last != null && last in clausePunct && cur.size >= 6 -> flush(Boundary.CLAUSE)
                next != null && bare(w) in sentenceEnders && next !in continuers && next !in sentenceEnders && cur.size >= 4 ->
                    flush(Boundary.SENTENCE)
                // In a long phrase, a participle verb (رہتے، کرتا، ہوتی) not followed by its helper ends a clause.
                cur.size >= 8 && next != null && next !in continuers && next !in sentenceEnders &&
                    bare(w).length >= 3 && (bare(w).endsWith("تے") || bare(w).endsWith("تا") || bare(w).endsWith("تی")) ->
                    flush(Boundary.CLAUSE)
                cur.size >= maxWords && next != null && next in clauseStarters -> flush(Boundary.CLAUSE)
            }
        }
        flush(Boundary.NONE)
        // Merge a tiny trailing phrase into the previous one.
        if (out.size >= 2 && out.last().text.split(' ').size <= 2) {
            val tail = out.removeAt(out.lastIndex)
            val prev = out.removeAt(out.lastIndex)
            out += Phrase(prev.text + " " + tail.text, tail.end)
        }
        return out
    }
}

/** Learns the book's own words and fixes rare one-letter look-alikes of frequent ones (e.g. نج → حج). */
class BookVocabulary(private val counts: MutableMap<String, Int> = mutableMapOf()) {

    val snapshot: Map<String, Int> get() = counts

    /** Real short words that are one letter away from common ones; never "corrected". */
    private val protectedWords = setOf(
        "حق", "رخ", "نہ", "جب", "تب", "اب", "سب", "کب", "ہم", "تم", "وہ", "یہ", "جو", "تو", "کو", "سے", "پر",
        "ہے", "ہو", "کی", "کے", "کا", "دو", "نو", "جس", "کس", "اس", "ان", "پس", "بس", "دن", "رب", "دل",
    )

    private fun words(text: String) = text.split(Regex("\\s+"))
        .map { w -> w.filter { it.isLetter() } }
        .filter { w -> w.length >= 2 && w.all { it in '؀'..'ۿ' } }

    fun learn(text: String) { words(text).forEach { counts[it] = (counts[it] ?: 0) + 1 } }

    /**
     * Replaces a word seen at most [rareMax] times with a single-letter variant seen at least [commonMin]
     * times and at least 8× more often. Punctuation around the word is kept.
     */
    fun correct(text: String, rareMax: Int = 1, commonMin: Int = 6): Pair<String, Int> {
        var fixes = 0
        val frequent = counts.filter { it.value >= commonMin }
        val out = text.lines().joinToString("\n") { line ->
            line.split(' ').joinToString(" ") { token ->
                val core = token.filter { it.isLetter() }
                if (core.length < 2 || !core.all { it in '؀'..'ۿ' }) return@joinToString token
                val seen = counts[core] ?: 0
                if (seen > rareMax || core in frequent || core in protectedWords) return@joinToString token
                val best = frequent.entries
                    .filter { (w, n) -> kotlin.math.abs(w.length - core.length) <= 1 && n >= 8 * maxOf(seen, 1) && UrduText.levenshtein(w, core) == 1 }
                    .maxByOrNull { it.value }
                    ?: return@joinToString token
                fixes++
                token.replace(core, best.key)
            }
        }
        return out to fixes
    }

    fun toJson(): String = org.json.JSONObject(counts as Map<*, *>).toString()

    companion object {
        fun fromJson(s: String): BookVocabulary {
            val o = org.json.JSONObject(s)
            val m = mutableMapOf<String, Int>()
            o.keys().forEach { k -> m[k] = o.optInt(k) }
            return BookVocabulary(m)
        }
    }
}

/** Accepts a proof-read version of a page only if it changed spelling and punctuation, never the words. */
object ProofCheck {
    private fun tokens(s: String) = s.split(Regex("\\s+"))
        .map { w -> w.filter { it.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }

    data class Result(val accepted: Boolean, val text: String, val changedWords: Int, val reason: String)

    fun verify(original: String, proofread: String): Result {
        val a = tokens(original)
        val b = tokens(proofread)
        if (b.isEmpty()) return Result(false, original, 0, "empty")
        if (a.size != b.size) return Result(false, original, 0, "word count ${a.size} → ${b.size}")
        var changed = 0
        for (i in a.indices) {
            if (a[i] == b[i]) continue
            val d = UrduText.levenshtein(a[i], b[i])
            if (d > 2 || d > maxOf(1, a[i].length * 2 / 5)) return Result(false, original, 0, "word ${i + 1} rewritten: ${a[i]} → ${b[i]}")
            changed++
        }
        if (changed > maxOf(3, a.size / 6)) return Result(false, original, 0, "too many changes ($changed)")
        return Result(true, proofread.trim(), changed, "ok")
    }
}
