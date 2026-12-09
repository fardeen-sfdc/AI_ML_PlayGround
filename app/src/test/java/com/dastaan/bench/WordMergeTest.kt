package com.dastaan.bench

import com.dastaan.bench.text.WordMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordMergeTest {
    @Test fun fixesMisreadWordsByMeaning() {
        val r = WordMerge.merge("دوصلے شرائط کے علاوہ جلولگ مکہ کے پاس", "دوسرے شرائط کے علاوہ، جو لوگ مکہ کے پاس")
        assertEquals("دوسرے شرائط کے علاوہ، جو لوگ مکہ کے پاس", r.text)
        assertEquals(2, r.changed)
    }

    @Test fun rejectsRewrites() {
        val ocr = "دیگر شرائط کے علاوہ جو لوگ"
        val r = WordMerge.merge(ocr, "دوسری شرطوں کے سوا وہ افراد")
        assertTrue(r.rejected > 0)
        assertTrue(r.text.contains("لوگ"))
    }

    @Test fun ignoresAddedWordsAndKeepsDroppedOnes() {
        val r = WordMerge.merge("جو لوگ مکہ کے پاس", "جو لوگ مکہ مکرمہ کے")
        assertEquals("جو لوگ مکہ کے پاس", r.text)
    }

    @Test fun keepsLinesAndPunctuation() {
        val r = WordMerge.merge("حج فرض ہے ۔\nاور جو لوگ", "حج فرض ہے۔\nاور جو لوگ")
        assertEquals(2, r.text.lines().size)
        assertTrue(r.text.lines()[1].startsWith("اور"))
        assertEquals("حج فرض ہے۔", r.text.lines()[0])
    }
}
