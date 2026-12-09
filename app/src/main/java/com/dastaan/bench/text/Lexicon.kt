package com.dastaan.bench.text

import android.content.Context

/** 150k Urdu words (urduhack/urdu-words, MIT), used to tell real words from misreadings. */
object Lexicon {
    @Volatile private var words: Set<String>? = null

    fun get(context: Context): Set<String> = words ?: synchronized(this) {
        words ?: context.assets.open("lexicon/urdu_words.txt").bufferedReader().useLines { s ->
            s.map { it.trim() }.filter { it.isNotEmpty() }.toHashSet()
        }.also { words = it }
    }
}
