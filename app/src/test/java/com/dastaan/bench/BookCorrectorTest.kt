package com.dastaan.bench

import com.dastaan.bench.text.BookCorrector
import org.junit.Assert.assertEquals
import org.junit.Test

class BookCorrectorTest {
    private val counts = mapOf("حضرت" to 40, "مولانا" to 60, "عیسی" to 30, "مسیح" to 12, "علیہ" to 25, "اللہ" to 50, "آخری" to 6)
    private val real = setOf("اور", "کے", "نے", "فرمایا", "آخری")
    private fun fix(s: String) = BookCorrector.correct(s, counts) { it in real }.text

    @Test fun fixesMisreadsTowardsTheBooksWords() {
        assertEquals("حضرت مولانا نے فرمایا", fix("حھرت عولانا نے فرمایا"))
        assertEquals("حضرت عیسی علیہ", fix("ضرت غیسی نلیہ"))
        assertEquals("مسیح", fix("مسیخ"))
    }

    @Test fun leavesRealAndArabicWordsAlone() {
        assertEquals("آخرت", fix("آخرت"))            // a real word, even though آخری is close and frequent
        assertEquals("وقال لما", fix("وقال لما"))      // Arabic-looking or short: no guessing
        assertEquals("اور کے", fix("اور کے"))
    }

    @Test fun dotDistanceIsCheap() {
        assertEquals(0.3, BookCorrector.distance("مسیخ", "مسیح"), 1e-9)
        assertEquals(1.0, BookCorrector.distance("حرت", "حضرت"), 1e-9)
    }
}
