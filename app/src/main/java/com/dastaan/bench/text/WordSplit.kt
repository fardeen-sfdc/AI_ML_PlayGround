package com.dastaan.bench.text

/**
 * Splits words the OCR ran together (کےلئے → کے لئے, ہویااپنا → ہو یا اپنا), so the voice says them
 * as separate words. A token is split only if it is not itself a known word and every piece is one.
 */
object WordSplit {

    /** Very common Urdu words: postpositions, pronouns, auxiliaries, conjunctions and frequent verbs. */
    val common: Set<String> = """
        کا کے کی کو سے میں پر تک نے ہی بھی تو اور یا کہ جو جس جن جب تب اگر مگر لیکن بلکہ کیونکہ چونکہ تاکہ
        ہے ہیں ہوں ہو تھا تھے تھی تھیں ہوا ہوئے ہوئی ہوگا ہوگی ہوں گے ہونا ہونے ہوتا ہوتے ہوتی ہوجائے جائے جائیں
        گا گے گی گیا گئے گئی جانا جانے جاتا جاتے جاتی کر کرنا کرنے کرتا کرتے کرتی کرے کریں کیا کیے کئے کی
        لیا لئے لیے لے لینا لینے لیتا دیا دیے دئے دے دینا دینے دیتا دیتے رہا رہے رہی رہنا رہتے سکتا سکتے سکتی سکے
        چاہئے چاہیے چاہتا والا والے والی وہ یہ وہی یہی یہاں وہاں اس ان اسے انہیں انہوں اپنا اپنے اپنی ہم تم آپ میرا
        میرے میری تیرا ہمارا ہمارے تمہارا کوئی کچھ کسی کس کب کہاں کیسے کیوں کون سب ہر ایک دو تین چار پانچ
        نہ نہیں مت بہت زیادہ کم پہلے بعد ساتھ لئے لیے طرح طور وقت دن رات بات کام لوگ شخص چیز جگہ حق حج
        اللہ رسول نبی صلی علیہ وسلم تعالی قرآن نماز روزہ زکوۃ مسئلہ مسائل حکم فرض واجب سنت مستحب جائز
        پھر اب جب تب ابھی یعنی مثلا غرض البتہ ورنہ خواہ نیز علاوہ بغیر سوا مطابق بارے دوران کبھی ہمیشہ
        آ آکر آنے آنا جا جاکر کہا کہتے کہنا بتا دیکھ دیکھا دیکھنا سمجھ وغیرہ ماں باپ بیٹا بیٹی بھائی بہن گھر مال
    """.trim().split(Regex("\\s+")).toSet()

    private fun core(t: String) = t.filter { it.isLetter() }
    private fun urdu(s: String) = s.isNotEmpty() && s.all { it in '؀'..'ۿ' }

    /** [known] adds words from the book itself (e.g. seen at least twice). */
    fun split(text: String, known: Set<String> = emptySet()): String {
        val words = common + known
        return text.lines().joinToString("\n") { line ->
            line.split(' ').joinToString(" ") { token -> splitToken(token, words) }
        }
    }

    private fun splitToken(token: String, words: Set<String>): String {
        val c = core(token)
        if (c.length < 4 || !urdu(c) || c in words || core(token).length != token.trimEnd { !it.isLetter() }.trimStart { !it.isLetter() }.length) return token
        val parts = segment(c, words) ?: return token
        if (parts.size < 2) return token
        // Keep punctuation that was before or after the word.
        val lead = token.takeWhile { !it.isLetter() }
        val trail = token.takeLastWhile { !it.isLetter() }
        return lead + parts.joinToString(" ") + trail
    }

    /** Fewest known pieces (2 to 4, each at least 2 letters, or the single letters و / آ), or null. */
    private fun segment(s: String, words: Set<String>): List<String>? {
        val n = s.length
        val best = arrayOfNulls<List<String>>(n + 1)
        best[0] = emptyList()
        for (i in 1..n) {
            for (j in maxOf(0, i - 12) until i) {
                val prev = best[j] ?: continue
                val piece = s.substring(j, i)
                if (piece.length < 2 && piece != "و" && piece != "آ") continue
                if (piece !in words) continue
                val cand = prev + piece
                if (cand.size <= 4 && (best[i] == null || cand.size < best[i]!!.size)) best[i] = cand
            }
        }
        return best[n]
    }
}
