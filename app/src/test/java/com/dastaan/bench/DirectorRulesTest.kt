package com.dastaan.bench

import com.dastaan.bench.director.Director
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectorRulesTest {
    private val page = """
        حج کی استطاعت ہونا
        یہ سرمایہ گھر والوں کی ضروریات کے علاوہ ہونا چاہئے۔ دکاندار کے لئے اتنا سرمایہ ہو۔
        عَنِ ابْنِ عَبَّاسٍ قَالَ وَقَّتَ رَسُوْلُ اللّٰهِ لِاَهْلِ الْمَدِيْنَةِ ذَالْحُلَيْفَةِ (بخاری و مسلم)
        مسئلہ: اگر کوئی شخص حج کرنے کے لئے دوسرے کو مال ہدیہ کرتا ہے تو اس کا قبول کرنا واجب نہیں۔
    """.trimIndent()

    @Test fun rulesBuildAScript() {
        val s = Director(null).rules(page)
        assertEquals("heading", s[0].type)
        assertEquals("emphasis", s[0].style)
        assertTrue(s.count { it.type == "narration" } >= 2)
        val quote = s.first { it.lang == "ar" }
        assertEquals("reverent_recitation", quote.style)
        val cite = s.first { it.type == "citation" }
        assertEquals("بخاری اور مسلم", cite.text)
        assertTrue(s.any { it.type == "ruling" && it.style == "emphasis" })
    }

    @Test fun directWithoutModelFallsBackToRules() {
        val r = kotlinx.coroutines.runBlocking { Director(null).direct(page) }
        assertEquals("rules", r.source)
        assertTrue(r.utterances.isNotEmpty())
    }

    @Test fun parsesGemmaLabels() {
        val raw = "1|emphasis|900\n2. respectful | 500\n**3|sad|1200**\n9|calm|400\n2|angry|100"
        val l = Director(null).parseLabels(raw, 3)
        assertEquals(3, l.size)
        assertEquals("emphasis" to 900, l[1])
        assertEquals("respectful" to 500, l[2])   // first label for a line wins
        assertEquals("sad" to 1200, l[3])
    }

    @Test fun guardRailsFixGemmaChoices() {
        val d = Director(null)
        val heading = com.dastaan.bench.director.Utterance("heading", "ur", "حج کی استطاعت ہونا", "emphasis", 900)
        assertEquals("emphasis", d.applyLabel(heading, "reverent_recitation", 1000).style)
        assertEquals("emphasis", d.applyLabel(heading, "calm", 800).style)
        val line = heading.copy(type = "narration")
        assertEquals("respectful", d.applyLabel(line, "reverent_recitation", null).style)
        assertEquals("respectful", d.applyLabel(line, "sad", null).style)   // guide: no drama
        val story = Director(null, com.dastaan.bench.director.Genre.STORY)
        assertEquals("sad", story.applyLabel(line, "sad", null).style)
        val arabic = heading.copy(type = "quote", lang = "ar", style = "reverent_recitation")
        assertEquals("reverent_recitation", d.applyLabel(arabic, "joyful", 500).style)
    }
}
