package com.dastaan.bench

import android.content.SharedPreferences
import com.dastaan.bench.cloud.GeminiQuota
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory SharedPreferences for the JVM tests. */
private class MemPrefs : SharedPreferences {
    val m = HashMap<String, Any?>()
    override fun getAll() = m
    override fun getString(k: String, d: String?) = m[k] as String? ?: d
    @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: MutableSet<String>?) = m[k] as MutableSet<String>? ?: d
    override fun getInt(k: String, d: Int) = m[k] as Int? ?: d
    override fun getLong(k: String, d: Long) = m[k] as Long? ?: d
    override fun getFloat(k: String, d: Float) = m[k] as Float? ?: d
    override fun getBoolean(k: String, d: Boolean) = m[k] as Boolean? ?: d
    override fun contains(k: String) = k in m
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        override fun putString(k: String, v: String?) = apply { m[k] = v }
        override fun putStringSet(k: String, v: MutableSet<String>?) = apply { m[k] = v }
        override fun putInt(k: String, v: Int) = apply { m[k] = v }
        override fun putLong(k: String, v: Long) = apply { m[k] = v }
        override fun putFloat(k: String, v: Float) = apply { m[k] = v }
        override fun putBoolean(k: String, v: Boolean) = apply { m[k] = v }
        override fun remove(k: String) = apply { m.remove(k) }
        override fun clear() = apply { m.clear() }
        override fun commit() = true
        override fun apply() {}
    }
}

class GeminiQuotaTest {
    private val models = listOf("gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite")

    @Test fun spreadsRequestsAcrossModels() {
        val q = GeminiQuota(MemPrefs())
        repeat(3) { q.record("gemini-4-hydrogen") }
        repeat(14) { q.record("gemini-3.8-flash") }
        // The least-used non-Lite model comes first, Lite (500/day) after the others; 3.8 Flash had
        // 14 requests this very minute (over its 5 per minute), so it goes to the back for now.
        assertEquals(listOf("gemini-3.6-flash", "gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash"), q.order(models, null, emptySet()))
    }

    @Test fun limitsAndFullModels() {
        val q = GeminiQuota(MemPrefs())
        assertEquals(500, q.dailyLimit("gemini-3.5-flash-lite"))
        assertEquals(20, q.dailyLimit("gemini-2.5-flash-lite"))
        assertEquals(10, q.dailyLimit("gemini-3.8-flash-tts"))
        repeat(6) { q.record("gemini-3.6-flash") }
        q.markFull("gemini-3.6-flash")                 // Google says full at 6: learn it
        assertEquals(6, q.dailyLimit("gemini-3.6-flash"))
        assertTrue("gemini-3.6-flash" !in q.order(models, null, emptySet()))
        assertTrue("gemini-4-hydrogen" !in q.order(models, null, setOf("gemini-4-hydrogen")))
    }

    @Test fun preferredModelFirst() {
        val q = GeminiQuota(MemPrefs())
        assertEquals("gemini-3.8-flash", q.order(models, "gemini-3.8-flash", emptySet()).first())
    }
}
