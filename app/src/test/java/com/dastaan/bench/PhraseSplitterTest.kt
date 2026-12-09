package com.dastaan.bench

import com.dastaan.bench.text.BookVocabulary
import com.dastaan.bench.text.PhraseSplitter
import com.dastaan.bench.text.PhraseSplitter.Boundary
import com.dastaan.bench.text.ProofCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhraseSplitterTest {
    // Page 7 with every full stop removed, as OCR often returns it.
    private val noStops = "دیگر شرائط کے علاوہ جو لوگ مکہ مکرمہ میں یا مکہ مکرمہ کے پاس نہیں رہتے ان پر حج فرض ہونے کے لئے استطاعت یعنی آنے جانے کا کرایہ اور حج کے دیگر اخراجات کے لئے سرمایہ ہونا چاہئے یہ سرمایہ گھر والوں کی اتنے عرصہ کی ضروریات کے علاوہ ہونا چاہئے"

    @Test fun breaksLongTextIntoBreaths() {
        val p = PhraseSplitter.split(noStops)
        assertTrue("several phrases: ${p.map { it.text }}", p.size >= 4)
        assertTrue(p.all { it.text.split(' ').size <= 22 })
        // A missing full stop after چاہئے is restored as a sentence boundary.
        assertTrue(p.any { it.text.endsWith("ہونا چاہئے") && it.end == Boundary.SENTENCE })
        assertTrue(p.any { it.text.startsWith("یعنی") })
    }

    @Test fun keepsContinuationTogether() {
        val p = PhraseSplitter.split("غرض ہر پیشہ والے کا یہی حکم ہے کہ اس کے پیشے کا ضروری سامان شمار ہوگا۔")
        assertEquals(1, p.size)
        assertEquals(Boundary.SENTENCE, p[0].end)
    }

    @Test fun vocabularyFixesRareLookAlike() {
        val v = BookVocabulary()
        repeat(10) { v.learn("حج کے فرض ہونے کی شرائط") }
        val (fixed, n) = v.correct("نج کے فرض ہونے کی شرائط")
        assertEquals("حج کے فرض ہونے کی شرائط", fixed)
        assertEquals(1, n)
        // A real word that is one letter away stays.
        assertEquals("یہ اس کا حق ہے", v.correct("یہ اس کا حق ہے").first)
    }

    @Test fun proofCheckAcceptsSpellingAndPunctuationOnly() {
        val ocr = "دیگر شراؤط کے علاوہ جو لوگ مکہ مکرمہ کے پاس نہیں رہتے"
        val ok = ProofCheck.verify(ocr, "دیگر شرائط کے علاوہ، جو لوگ مکہ مکرمہ کے پاس نہیں رہتے۔")
        assertTrue(ok.reason, ok.accepted)
        assertEquals(1, ok.changedWords)
        val rewritten = ProofCheck.verify(ocr, "دوسری شرطوں کے علاوہ وہ لوگ جو مکہ کے قریب نہیں رہتے")
        assertFalse(rewritten.accepted)
        val dropped = ProofCheck.verify(ocr, "دیگر شرائط کے علاوہ جو لوگ مکہ کے پاس نہیں رہتے")
        assertFalse(dropped.accepted)
    }
}
