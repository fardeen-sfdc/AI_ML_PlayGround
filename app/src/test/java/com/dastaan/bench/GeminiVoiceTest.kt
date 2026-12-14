package com.dastaan.bench

import com.dastaan.bench.cloud.GeminiVoice
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiVoiceTest {
    @Test fun promptCarriesDirectionsAndText() {
        val p = GeminiVoice.prompt("[NARRATION][sad] اور ہم سب نے توبہ کی۔\n[ARABIC][solemn] إِنَّمَا الْأَعْمَالُ بِالنِّيَّاتِ", "تذکرہ")
        assertTrue(p.contains("(sad and moved, slower) اور ہم سب نے توبہ کی۔"))
        assertTrue(p.contains("(recite this in proper Arabic, slowly and reverently) إِنَّمَا"))
        assertTrue(p.contains("never read the parentheses aloud"))
    }

    @Test fun elderPersonaKeepsTextVerbatimWithStylePerLine() {
        val sp = GeminiVoice.speech("[NARRATION][sad] اور ہم سب نے توبہ کی۔", GeminiVoice.persona("dada"))
        assertTrue(sp.lines.single().first == "اور ہم سب نے توبہ کی۔")      // text sent as-is
        assertTrue(sp.lines.single().second.contains("grandfather") && sp.lines.single().second.contains("sad"))
        assertTrue(GeminiVoice.persona("nani").voice == "Gacrux")
    }
}
