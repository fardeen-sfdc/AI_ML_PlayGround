package com.dastaan.bench.text

/**
 * Merges a proof-read page into the OCR text word by word.
 *
 * The two word lists are aligned (allowing a word to be split or joined, e.g. جلولگ → جو لوگ).
 * A corrected word is taken when it still looks like what was printed (similar letters); a word the
 * model invented is ignored, and a word it dropped is kept. So meaning-based fixes get through,
 * while a rewrite of the sentence cannot. Line breaks of the OCR text are kept.
 */
object WordMerge {

    data class Result(val text: String, val changed: Int, val rejected: Int)

    private class Tok(val raw: String, val line: Int) {
        val core: String = raw.filter { it.isLetterOrDigit() }
    }

    private fun tokens(s: String): List<Tok> =
        s.lines().flatMapIndexed { li, line -> line.split(Regex("\\s+")).filter { it.isNotBlank() }.map { Tok(it, li) } }

    /** 0.0 = same letters, 1.0 = nothing in common. */
    private fun distance(a: String, b: String): Double {
        if (a == b) return 0.0
        if (a.isEmpty() || b.isEmpty()) return 1.0
        return UrduText.levenshtein(a, b).toDouble() / maxOf(a.length, b.length)
    }

    /** How different a correction may be and still count as "the same printed word". */
    private fun limit(original: String) = if (original.length <= 2) 0.5 else 0.6

    /** "ہے۔ ۔" → "ہے۔": drop a lone punctuation token that repeats the end of the word before it. */
    private fun dedupePunctuation(words: List<String>): List<String> {
        val res = ArrayList<String>()
        for (w in words) {
            val lone = w.none { it.isLetterOrDigit() }
            if (lone && res.isNotEmpty() && res.last().endsWith(w)) continue
            res += w
        }
        return res
    }

    fun merge(ocr: String, proofread: String): Result {
        val a = tokens(ocr)
        val b = tokens(proofread)
        if (a.isEmpty()) return Result(ocr, 0, 0)
        if (b.isEmpty()) return Result(ocr, 0, 0)
        val n = a.size; val m = b.size
        val inf = Double.MAX_VALUE / 4
        val dp = Array(n + 1) { DoubleArray(m + 1) { inf } }
        val op = Array(n + 1) { IntArray(m + 1) }   // 1 sub, 2 del(a), 3 ins(b), 4 merge a2->b1, 5 split a1->b2
        dp[0][0] = 0.0
        for (i in 0..n) for (j in 0..m) {
            val cur = dp[i][j]; if (cur >= inf) continue
            if (i < n && j < m) {
                val c = cur + distance(a[i].core, b[j].core)
                if (c < dp[i + 1][j + 1]) { dp[i + 1][j + 1] = c; op[i + 1][j + 1] = 1 }
            }
            if (i < n && cur + 1.0 < dp[i + 1][j]) { dp[i + 1][j] = cur + 1.0; op[i + 1][j] = 2 }
            if (j < m) {
                // Punctuation-only tokens are free to insert.
                val c = cur + if (b[j].core.isEmpty()) 0.0 else 1.0
                if (c < dp[i][j + 1]) { dp[i][j + 1] = c; op[i][j + 1] = 3 }
            }
            if (i + 1 < n && j < m && a[i].core.isNotEmpty() && a[i + 1].core.isNotEmpty() && b[j].core.isNotEmpty()) {
                val dj = distance(a[i].core + a[i + 1].core, b[j].core)
                // A join must need both words; otherwise it is really a dropped word.
                val needsBoth = distance(a[i].core, b[j].core) >= dj && distance(a[i + 1].core, b[j].core) >= dj
                val c = cur + dj + 0.1
                if (needsBoth && c < dp[i + 2][j + 1]) { dp[i + 2][j + 1] = c; op[i + 2][j + 1] = 4 }
            }
            if (i < n && j + 1 < m && a[i].core.isNotEmpty() && b[j].core.isNotEmpty() && b[j + 1].core.isNotEmpty()) {
                val ds = distance(a[i].core, b[j].core + b[j + 1].core)
                // A split must use both words; otherwise it is really an added word.
                val usesBoth = distance(a[i].core, b[j].core) >= ds && distance(a[i].core, b[j + 1].core) >= ds
                val c = cur + ds + 0.1
                if (usesBoth && c < dp[i + 1][j + 2]) { dp[i + 1][j + 2] = c; op[i + 1][j + 2] = 5 }
            }
        }

        // Walk back, collecting (line, word) in reverse.
        val out = ArrayList<Pair<Int, String>>()
        var changed = 0; var rejected = 0
        var i = n; var j = m
        while (i > 0 || j > 0) {
            when (op[i][j]) {
                1 -> {
                    val x = a[i - 1]; val y = b[j - 1]
                    if (x.core == y.core || distance(x.core, y.core) <= limit(x.core)) {
                        if (x.core != y.core) changed++
                        out += x.line to y.raw
                    } else { rejected++; out += x.line to x.raw }
                    i--; j--
                }
                2 -> { out += a[i - 1].line to a[i - 1].raw; i-- }
                3 -> {
                    // An added word is ignored; added punctuation is kept on the line before it.
                    val y = b[j - 1]
                    if (y.core.isEmpty()) out += (a.getOrNull(i - 1)?.line ?: 0) to y.raw else rejected++
                    j--
                }
                4 -> {
                    val x1 = a[i - 2]; val x2 = a[i - 1]; val y = b[j - 1]
                    if (distance(x1.core + x2.core, y.core) <= limit(x1.core + x2.core)) { changed++; out += x1.line to y.raw }
                    else { rejected++; out += x2.line to x2.raw; out += x1.line to x1.raw }
                    i -= 2; j--
                }
                5 -> {
                    val x = a[i - 1]; val y1 = b[j - 2]; val y2 = b[j - 1]
                    if (distance(x.core, y1.core + y2.core) <= limit(x.core)) { changed++; out += x.line to y2.raw; out += x.line to y1.raw }
                    else { rejected++; out += x.line to x.raw }
                    i--; j -= 2
                }
                else -> break
            }
        }
        out.reverse()

        val lines = ocr.lines().size
        val text = (0 until lines).joinToString("\n") { li -> dedupePunctuation(out.filter { it.first == li }.map { it.second }).joinToString(" ") }
            .lines().filter { it.isNotBlank() }.joinToString("\n")
        return Result(text, changed, rejected)
    }
}
