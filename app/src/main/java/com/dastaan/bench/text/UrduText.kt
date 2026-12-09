package com.dastaan.bench.text

import java.text.Normalizer

/** Urdu/Arabic text helpers: scoring, Arabic detection, honorific expansion. Pure Kotlin, no Android. */
object UrduText {

    // Letter variants folded together only for scoring, so OCR is not punished for ي vs ی etc.
    private val fold = mapOf(
        'ي' to 'ی', 'ى' to 'ی', 'ئ' to 'ی', 'ے' to 'ی', 'ۓ' to 'ی',
        'ك' to 'ک',
        'ه' to 'ہ', 'ة' to 'ہ', 'ۀ' to 'ہ', 'ھ' to 'ہ', 'ۃ' to 'ہ',
        'أ' to 'ا', 'إ' to 'ا', 'آ' to 'ا', 'ٱ' to 'ا',
        'ؤ' to 'و',
    )

    private fun isMark(c: Char) = c in 'ً'..'ٟ' || c == 'ٰ' || c in 'ؐ'..'ؚ'

    /** Letters only, variants folded, diacritics and punctuation removed. */
    fun foldForScoring(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFC)
        val sb = StringBuilder(n.length)
        for (c in n) {
            val m = fold[c] ?: c
            if (m in '؀'..'ۿ' && !isMark(m) && m.isLetter()) sb.append(m)
        }
        return sb.toString()
    }

    fun levenshtein(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** Character error rate, 0.0 = perfect. */
    fun cer(reference: String, hypothesis: String): Double {
        val r = foldForScoring(reference)
        val h = foldForScoring(hypothesis)
        if (r.isEmpty()) return 0.0
        return levenshtein(r, h).toDouble() / r.length
    }

    /** CER of a partial reading against the best-matching stretch of the reference (free start and end). */
    fun cerPartial(reference: String, hypothesis: String): Double {
        val r = foldForScoring(reference)
        val h = foldForScoring(hypothesis)
        if (h.isEmpty()) return 1.0
        var prev = IntArray(r.length + 1) { 0 }
        var cur = IntArray(r.length + 1)
        for (i in 1..h.length) {
            cur[0] = i
            for (j in 1..r.length) {
                val cost = if (h[i - 1] == r[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev.min().toDouble() / h.length
    }

    /** How many reference words appear (folded) in the hypothesis. */
    fun wordHits(reference: String, hypothesis: String): Pair<Int, Int> {
        val refWords = reference.split(Regex("\\s+")).map { foldForScoring(it) }.filter { it.isNotEmpty() }
        val hypWords = hypothesis.split(Regex("\\s+")).map { foldForScoring(it) }.filter { it.isNotEmpty() }.toSet()
        return refWords.count { it in hypWords } to refWords.size
    }

    private const val URDU_ONLY = "ٹڈڑںےھہیگچپژکۓۃ"

    // Letter forms used by Arabic but not by Urdu spelling (Arabic yeh, kaf, heh, teh marbuta, alef maksura).
    private const val ARABIC_ONLY = "يكهةى"

    /**
     * True when a line is Arabic (Quran/hadith) rather than Urdu: either heavily vowelled, or written with
     * Arabic letter forms and no Urdu-only letters (catches unvowelled hadith too).
     */
    fun isArabicPassage(line: String): Boolean {
        val letters = line.count { it in 'ؠ'..'ي' || it in 'ٮ'..'ۓ' }
        if (letters < 8) return false
        val marks = line.count { it in 'ً'..'ْ' || it == 'ٰ' }
        val urdu = line.count { it in URDU_ONLY }
        val arabic = line.count { it in ARABIC_ONLY }
        val vowelled = marks.toDouble() / letters > 0.25 && urdu.toDouble() / letters < 0.08
        val arabicForms = arabic >= 3 && arabic > urdu * 3
        return vowelled || arabicForms
    }

    private val listMarker = Regex("^\\s*[ivxIVX]+\\s*[-–)]")
    private val foreignScript = Regex("[\\u2E80-\\u9FFF\\uAC00-\\uD7AF\\u3040-\\u30FF]")
    private val latinRun = Regex("[A-Za-z]+")

    /**
     * Removes characters from other scripts that a vision model sometimes mixes into Urdu words
     * (e.g. Chinese or Latin letters inside a word). Roman-numeral list markers at a line start are kept.
     */
    fun cleanScript(text: String): String = text.lines().joinToString("\n") { line ->
        val marker = listMarker.find(line)?.value ?: ""
        val rest = line.substring(marker.length)
        marker + rest.replace(foreignScript, "").replace(latinRun, "")
    }

    private val honorifics = linkedMapOf(
        "ﷺ" to " صلی اللہ علیہ وسلم ",
        "ؐ" to " صلی اللہ علیہ وسلم ",
        "ؑ" to " علیہ السلام ",
        "ؒ" to " رحمۃ اللہ علیہ ",
        "ؓ" to " رضی اللہ عنہ ",
        "ﷻ" to " جل جلالہ ",
    )

    /** Spell out honorific symbols so a voice can say them. */
    fun expandHonorifics(s: String): String {
        var out = s
        for ((k, v) in honorifics) out = out.replace(k, v)
        return out.replace(Regex("[ \\t]+"), " ").trim()
    }

    /** Split long text into pieces a TTS engine accepts, preferring sentence ends. */
    fun chunkForTts(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val parts = mutableListOf<String>()
        val sentences = text.split(Regex("(?<=[۔؟!.?])\\s*"))
        val buf = StringBuilder()
        for (s in sentences) {
            if (s.isBlank()) continue
            if (buf.length + s.length + 1 > maxLen && buf.isNotEmpty()) {
                parts += buf.toString().trim(); buf.clear()
            }
            if (s.length > maxLen) {
                s.chunked(maxLen).forEach { parts += it }
            } else {
                buf.append(s).append(' ')
            }
        }
        if (buf.isNotBlank()) parts += buf.toString().trim()
        return parts
    }
}
