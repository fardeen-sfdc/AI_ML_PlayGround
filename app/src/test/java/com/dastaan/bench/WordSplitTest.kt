package com.dastaan.bench

import com.dastaan.bench.text.WordSplit
import org.junit.Assert.assertEquals
import org.junit.Test

class WordSplitTest {
    @Test fun splitsRunTogetherWords() {
        assertEquals("کے لئے ہل،", WordSplit.split("کےلئے ہل،"))
        assertEquals("شخص ہو یا اپنا رشتہ", WordSplit.split("شخص ہویااپنا رشتہ"))
        assertEquals("اور اگر ہدیہ قبول کر لیا تو حج", WordSplit.split("اوراگر ہدیہ قبول کرلیا تو حج"))
    }

    @Test fun leavesRealWordsAlone() {
        assertEquals("سرمایہ ضروریات استطاعت", WordSplit.split("سرمایہ ضروریات استطاعت"))
        assertEquals("حج کے فرض ہونے کی شرائط", WordSplit.split("حج کے فرض ہونے کی شرائط"))
    }

    @Test fun usesTheBooksOwnWords() {
        assertEquals("ٹریکٹر وغیرہ", WordSplit.split("ٹریکٹروغیرہ", setOf("ٹریکٹر")))
        assertEquals("حج کے خرچہ", WordSplit.split("حج کےخرچہ", setOf("خرچہ")))
    }

    @Test fun keepsPunctuation() {
        assertEquals("قبول کر لیا۔", WordSplit.split("قبول کرلیا۔"))
        assertEquals("(کر لیا)", WordSplit.split("(کرلیا)"))
    }
}
