package com.dastaan.bench

import com.dastaan.bench.director.Director
import com.dastaan.bench.text.TextAssembly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextAssemblyTest {
    // Real OCR output from the tablet (page 7, Gemma 4 E2B), lines wrapped by the page width.
    private val ocr = """
        7
        # حج کے فرض ہونے کی شرائط
        حج کی استطاعت ہونا
        دیگر شرائط کے علاوہ جو لوگ مکہ مکرمہ میں یا مکہ مکرمہ کے پاس نہیں رہتے
        ان پر حج فرض ہونے کے لئے استطاعت یعنی آنے جانے کا کرایہ اور حج کے
        دیگر اخراجات کے لئے سرمایہ ہونا چاہئے۔
        مسئلہ: اگر کوئی شخص حج کرنے کے لئے دوسرے کو مال ہدیہ کرتا ہے تو اس کا
        قبول کرنا واجب نہیں۔
        i- کسی کے پاس ایک مکان ہے لیکن وہ اتنا بڑا ہے کہ اس کا تھوڑا سا حصہ
    """.trimIndent()

    @Test fun joinsWrappedLinesAndDropsPageNumber() {
        val lines = TextAssembly.assemble(ocr).lines()
        assertEquals("# حج کے فرض ہونے کی شرائط", lines[0])
        assertEquals("حج کی استطاعت ہونا", lines[1])
        assertTrue(lines[2].startsWith("دیگر شرائط") && lines[2].endsWith("ہونا چاہئے۔"))
        assertTrue(lines[3].startsWith("مسئلہ") && lines[3].endsWith("واجب نہیں۔"))
        assertTrue(lines[4].startsWith("i-"))
        assertEquals(5, lines.size)
    }

    @Test fun directorSpeaksWholeSentences() {
        val s = Director(null).rules(ocr)
        assertEquals(listOf("heading", "heading"), s.take(2).map { it.type })
        assertTrue(s.any { it.type == "ruling" })
        assertTrue("no phrase longer than 22 words", s.all { it.text.split(' ').size <= 22 })
        assertEquals("حج کے فرض ہونے کی شرائط", s[0].text)
        assertTrue(s.none { it.text == "7" })
    }
}
