package com.dastaan.bench

import com.dastaan.bench.text.UrduText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrduTextTest {
    @Test fun perfectTextHasZeroCer() {
        val s = "حج کی استطاعت ہونا"
        assertEquals(0.0, UrduText.cer(s, s), 1e-9)
    }

    @Test fun letterVariantsAreNotPunished() {
        // Arabic yeh/kaf/heh vs Urdu forms
        assertEquals(0.0, UrduText.cer("کی ہونا", "كي هونا"), 1e-9)
    }

    @Test fun cerCountsErrors() {
        val cer = UrduText.cer("ابجد", "ابجح")
        assertEquals(0.25, cer, 1e-9)
    }

    @Test fun detectsVowelledArabic() {
        assertTrue(UrduText.isArabicPassage("عَنِ ابْنِ عَبَّاسٍ قَالَ وَقَّتَ رَسُوْلُ اللّٰهِ لِاَهْلِ الْمَدِيْنَةِ"))
        assertFalse(UrduText.isArabicPassage("حضرت عبداللہ بن عباس کہتے ہیں رسول اللہ نے میقات قرار دیا"))
    }

    @Test fun expandsHonorifics() {
        val out = UrduText.expandHonorifics("رسول اللہ ﷺ نے")
        assertTrue(out.contains("صلی اللہ علیہ وسلم"))
        assertFalse(out.contains("ﷺ"))
    }

    @Test fun chunksLongText() {
        val text = (1..50).joinToString(" ") { "یہ جملہ نمبر $it ہے۔" }
        val parts = UrduText.chunkForTts(text, 100)
        assertTrue(parts.all { it.length <= 100 })
        assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }
}
