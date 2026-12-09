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

class DegenerationTest {
    @Test fun catchesLoops() {
        val s = "- VC\n- N\n" + "N) ".repeat(80)
        org.junit.Assert.assertTrue(com.dastaan.bench.llm.Degeneration.isLooping(s))
    }

    @Test fun normalTextIsNotALoop() {
        val s = "یہ سرمایہ گھر والوں کی اتنے عرصہ کی ضروریات کے علاوہ ہونا چاہئے۔ دکاندار کے لئے اتنا سرمایہ جس سے وہ واپس آ کر اپنا کام چلا سکے اور کاشتکار کے لئے ہل، بیل یا ٹریکٹر وغیرہ بھی حج کے خرچہ کے علاوہ ہونا چاہئے۔"
        org.junit.Assert.assertFalse(com.dastaan.bench.llm.Degeneration.isLooping(s))
    }

    @Test fun detectsUnvowelledHadith() {
        assertTrue(UrduText.isArabicPassage("الحج والعمرة فمن كان دونهم فمهله من أهله كذلك وكذاك"))
        assertFalse(UrduText.isArabicPassage("گزریں حج اور عمرہ کے لئے اور جو لوگ میقاتوں کے اندر رہتے ہیں"))
    }

    @Test fun removesForeignScriptButKeepsListMarkers() {
        assertEquals("اگر مقات پر واپس", UrduText.cleanScript("اگر م义قات پر واپس"))
        assertEquals("جو لوگ موں کے اندر", UrduText.cleanScript("جو لوگ مiquelوں کے اندر"))
        assertEquals("iii- کسی کے پاس", UrduText.cleanScript("iii- کسی کے پاس"))
    }
}
