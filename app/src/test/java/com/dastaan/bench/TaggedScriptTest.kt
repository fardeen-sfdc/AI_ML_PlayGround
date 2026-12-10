package com.dastaan.bench

import com.dastaan.bench.cloud.GeminiReader
import com.dastaan.bench.director.Genre
import com.dastaan.bench.director.TaggedScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaggedScriptTest {
    // From the user's AI Studio test on Tazkira page 30.
    private val page = """
        [NARRATION][neutral] ان بیچاروں کو اقرار کرنا پڑا۔
        [QUOTE][solemn] جب اس طرح کے انتظام آپ لوگ کریں گے تو پھر ہم اللہ کی مدد کے قابل نہیں رہیں گے۔
        [NARRATION][sad] اور ہم سب نے توبہ کی اور معافی مانگی۔
        [HEADING][neutral] ۷
        [ARABIC][solemn] إِنَّمَا الْأَعْمَالُ بِالنِّيَّاتِ
        [NARRATION][neutral] جہاں تک اس ناچیز کو یاد ہے، مرادآباد کا یہ
    """.trimIndent()

    @Test fun parsesTagsAndTones() {
        val lines = TaggedScript.parse(page)
        assertEquals(6, lines.size)
        assertEquals("QUOTE", lines[1].tag); assertEquals("solemn", lines[1].tone)
        assertTrue(TaggedScript.plainText(page).startsWith("ان بیچاروں"))
    }

    @Test fun mapsToSpokenScript() {
        val u = TaggedScript.toUtterances(page, Genre.STORY)
        assertTrue(u.any { it.lang == "ar" && it.style == "reverent_recitation" })
        assertTrue(u.any { it.style == "sad" })
        assertTrue(u.any { it.type == "heading" })
        // The last sentence runs onto the next page: almost no pause.
        assertEquals(60, u.last().pauseAfterMs)
    }

    @Test fun splitsBatchReplies() {
        val reply = "=== PAGE 30 ===\n[NARRATION][neutral] ایک\n=== PAGE 31 ===\n[NARRATION][neutral] دو\n"
        val m = GeminiReader.splitPages(reply, 30, 2)
        assertEquals(setOf(30, 31), m.keys)
        assertEquals("[NARRATION][neutral] دو", m[31])
        // Relative numbering also works.
        assertEquals(setOf(30, 31), GeminiReader.splitPages("=== PAGE 1 ===\nا\n=== PAGE 2 ===\nب", 30, 2).keys)
    }
}
