package com.dastaan.bench.text

/**
 * Fixes misread words using the book itself. A word that is not a real Urdu word (not in the
 * 150k-word urduhack list) and is rare in this book is replaced by a frequent word of the book that
 * looks almost the same: letters with the same body but different dots (ح ج خ چ, ب ت ث ن ی ...)
 * count as near-identical, and at most one letter may be missing or extra.
 * So حرت → حضرت in a book where حضرت appears often, but nothing changes in a book where it doesn't.
 */
object BookCorrector {
    private val groups = listOf("حجخچ", "بپتٹثنیئےيى", "دڈذ", "رڑزژ", "سش", "صض", "طظ", "عغ", "فق", "کگك", "ہھةۃهۂ", "اآأإ", "وؤ")
    private val body: Map<Char, Char> = buildMap { groups.forEach { g -> g.forEach { put(it, g[0]) } } }

    private fun sub(a: Char, b: Char) = when {
        a == b -> 0.0
        body[a] != null && body[a] == body[b] -> 0.3
        else -> 1.0
    }

    /** Edit distance where swapping dots costs 0.3 and anything else costs 1. */
    fun distance(a: String, b: String): Double {
        var prev = DoubleArray(b.length + 1) { it.toDouble() }
        var cur = DoubleArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i.toDouble()
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + sub(a[i - 1], b[j - 1]))
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    private const val arabicOnly = "كيةهأإءؤ"

    /** Real words missing from the word list that books like these use often. */
    private val extraWords = setOf(
        "آخرت", "حالت", "محنت", "دعوت", "تبلیغ", "تبلیغی", "جماعت", "جماعتیں", "اجتماع", "حضرت", "مولانا", "صاحبزادہ",
        "صاحبزادی", "رحمۃ", "علیہ", "السلام", "تعالی", "تعالیٰ", "رضی", "عنہ", "عنہا", "صحابہ", "صحابی", "حدیث", "احادیث",
        "شریعت", "قیامت", "نبوت", "رسالت", "امت", "ملائکہ", "مسیح", "دجال", "مہدی", "نزول", "شیخ", "مدظلہ", "مرحوم",
    )

    private fun core(t: String) = t.filter { it.isLetter() }
    private fun urdu(s: String) = s.isNotEmpty() && s.all { it in '؀'..'ۿ' }

    data class Result(val text: String, val fixes: List<Pair<String, String>>)

    fun correct(
        text: String,
        bookCounts: Map<String, Int>,
        minCount: Int = 4,
        isRealWord: (String) -> Boolean,
    ): Result {
        val frequent = bookCounts.filter { it.value >= minCount && it.key.length >= 3 }
        val fixes = ArrayList<Pair<String, String>>()
        val out = text.lines().joinToString("\n") { line ->
            line.split(' ').joinToString(" ") { token ->
                val c = core(token)
                // Skip Arabic (Quran, hadith) words: they are not in an Urdu word list but are not misreadings.
                if (c.length < 3 || !urdu(c) || c.any { it in arabicOnly } || isRealWord(c) || c in extraWords) return@joinToString token
                val seen = bookCounts[c] ?: 0
                if (seen >= minCount) return@joinToString token
                val best = frequent.entries
                    .filter { (w, n) -> kotlin.math.abs(w.length - c.length) <= 1 && n >= 3 * maxOf(seen, 1) }
                    .map { it to distance(c, it.key) }
                    // Dot-only differences are always fine; one missing/extra letter only for longer words
                    // or very frequent targets, as short words have too many look-alikes.
                    .filter { it.second <= 0.6 || (it.second <= 1.0 && (c.length >= 4 || it.first.value >= 15)) }
                    .minWithOrNull(compareBy<Pair<Map.Entry<String, Int>, Double>> { it.second }.thenByDescending { it.first.value })
                    ?: return@joinToString token
                fixes += c to best.first.key
                token.replace(c, best.first.key)
            }
        }
        return Result(out, fixes)
    }
}
