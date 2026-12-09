package com.dastaan.bench

import com.dastaan.bench.ocr.UtrnetCore
import com.dastaan.bench.ocr.UtrnetCore.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UtrnetCoreTest {
    @Test fun junkLines() {
        assertTrue(UtrnetCore.isJunk("000-A60-9ماجا۔۷d-20600"))
        assertTrue(UtrnetCore.isJunk("2101d-0ح22م / ۲۔ / /: Sp-rd۴ [Wdaac6- AaEcec)۔"))
        assertTrue(UtrnetCore.isJunk("۶)"))
        assertFalse(UtrnetCore.isJunk("۳محم۲۲ھ کوجس دن کہ مدرسر مظاہ علوم کا سالانہ جلہ تھا"))
        assertFalse(UtrnetCore.isJunk("نكاخ"))
    }

    @Test fun marginNotes() {
        // Real boxes from Tazkira page 80: a margin note "۳ محرا" beside a full line.
        val full = Box(203f, 1190f, 1784f, 1300f, .9f)
        val note = Box(1656f, 1260f, 1800f, 1330f, .5f)
        val next = Box(169f, 1344f, 2002f, 1460f, .9f)
        val heading = Box(1734f, 1060f, 2008f, 1170f, .8f)
        val kept = UtrnetCore.dropMarginNotes(listOf(heading, full, note, next))
        assertEquals(listOf(heading, full, next), kept)
    }

    @Test fun ctcCollapsesRepeatsAndBlanks() {
        val chars = listOf("", "ا", "ب")
        // steps: ا ا blank ا ب ب
        val l = floatArrayOf(0f, 9f, 0f, 0f, 9f, 0f, 9f, 0f, 0f, 0f, 9f, 0f, 0f, 0f, 9f, 0f, 0f, 9f)
        assertEquals("ااب", UtrnetCore.ctcDecode(l, 6, 3, chars))
    }
}
