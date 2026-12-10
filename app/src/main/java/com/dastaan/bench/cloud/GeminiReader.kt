package com.dastaan.bench.cloud

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

/**
 * Reads book pages with Gemini: clean text, punctuation, vowel marks on hard words, numbers written
 * out for speaking, and a tag + tone per line (the format the user tested in AI Studio).
 */
object GeminiReader {

    fun prompt(title: String, firstPage: Int, count: Int) = """
You are transcribing pages of a printed Urdu book${if (title.isNotBlank()) " titled \"$title\"" else ""} so it can be read aloud as an audiobook.
There are $count page images, pages $firstPage to ${firstPage + count - 1}, in order.

Read each page carefully, understand what each sentence says, and write it out exactly as the author wrote it.

Rules:
1. Write every word exactly as printed. Where the print is damaged or unclear, use the meaning of the sentence to choose the right word. Never summarise, translate, modernise or skip text.
2. Leave out page numbers, running headers and footers, website or Telegram stamps, and scanning marks.
3. Margin notes and footnotes: put them at the end of that page, each marked [NOTE].
4. Add correct Urdu punctuation (۔ ، ؟ !) so it reads naturally aloud.
5. Add vowel marks (zabar, zer, pesh, jazm, tashdeed) ONLY on words a reader could easily mispronounce, e.g. کاشْتکار. Do not add them everywhere.
6. Keep Arabic (Quran, hadith, duas) exactly as printed, with its diacritics, on its own [ARABIC] line.
7. This text will be spoken: write numbers, years and dates as Urdu words (۱۳۸۴ھ → تیرہ سو چوراسی ہجری), and write out symbols and abbreviations (ﷺ → صلی اللہ علیہ وسلم, رح → رحمۃ اللہ علیہ, رض → رضی اللہ عنہ).
8. Write one sentence per line, each starting with a tag:
   [HEADING] titles and headings
   [NARRATION] normal text
   [QUOTE] words someone speaks or writes
   [ARABIC] Arabic passages
   [POETRY] verse
   After the tag, add one tone word in brackets: neutral, respectful, sad, joyful, urgent, solemn, or questioning.
   Example: [NARRATION][respectful] حضرت جی نے فرمایا کہ ...
9. If a word is truly unreadable, write [؟] instead of guessing.
10. If a sentence continues onto the next page, end the page where the printed page ends; do not move words between pages.

Start each page with a line === PAGE n === (n = the page number), then its tagged lines. Output nothing else.
""".trimIndent()

    /** Page bitmap -> JPEG small enough to send (long side about 2000 px). */
    fun jpeg(page: Bitmap, longSide: Int = 2000): ByteArray {
        val s = minOf(1f, longSide.toFloat() / maxOf(page.width, page.height))
        val b = if (s < 1f) Bitmap.createScaledBitmap(page, (page.width * s).toInt(), (page.height * s).toInt(), true) else page
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 85, out)
        if (b !== page) b.recycle()
        return out.toByteArray()
    }

    /** Splits the reply into page number -> tagged text. */
    fun splitPages(reply: String, firstPage: Int, count: Int): Map<Int, String> {
        val marker = Regex("^\\s*=+\\s*PAGE\\s*(\\d+)\\s*=+\\s*$", RegexOption.IGNORE_CASE)
        val out = LinkedHashMap<Int, StringBuilder>()
        var cur: Int? = if (count == 1) firstPage else null
        for (line in reply.lines()) {
            val m = marker.find(line)
            if (m != null) {
                val n = m.groupValues[1].toInt()
                cur = if (n in firstPage until firstPage + count) n else if (n in 1..count) firstPage + n - 1 else null
                continue
            }
            val p = cur ?: continue
            out.getOrPut(p) { StringBuilder() }.appendLine(line)
        }
        return out.mapValues { it.value.toString().trim() }.filterValues { it.isNotEmpty() }
    }
}
