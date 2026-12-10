package com.dastaan.bench

import com.dastaan.bench.cloud.GeminiVoice
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiVoiceTest {
    @Test fun promptCarriesDirectionsAndText() {
        val p = GeminiVoice.prompt("[NARRATION][sad] اور ہم سب نے توبہ کی۔\n[ARABIC][solemn] إِنَّمَا الْأَعْمَالُ بِالنِّيَّاتِ", "تذکرہ")
        assertTrue(p.contains("(sad, moved, slower) اور ہم سب نے توبہ کی۔"))
        assertTrue(p.contains("(recite in proper Arabic, slowly and reverently) إِنَّمَا"))
        assertTrue(p.contains("never read the parentheses aloud"))
    }
}
