package com.dastaan.bench.cloud

import android.content.SharedPreferences
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Shares Gemini's free allowance fairly across models. Counts every request per model per day
 * (refused ones too: Google counts them), knows each model's daily and per-minute limits (from the
 * free-tier table, corrected when Google says a limit is reached), and always picks the model with
 * the most allowance left, so no single model is drained while others sit unused.
 */
class GeminiQuota(private val prefs: SharedPreferences) {

    data class Usage(val model: String, val used: Int, val limit: Int, val note: String? = null)

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("America/Los_Angeles") }.format(Date())

    private fun load(): JSONObject {
        val j = runCatching { JSONObject(prefs.getString("geminiQuota", "{}")!!) }.getOrDefault(JSONObject())
        if (j.optString("day") != today()) {
            // Everything resets with Google's daily reset: counts, full models, skipped models, learned limits.
            return JSONObject().put("day", today()).put("used", JSONObject()).put("full", JSONObject())
                .put("limits", JSONObject()).put("skipped", JSONObject())
        }
        if (!j.has("skipped")) j.put("skipped", JSONObject())
        return j
    }

    private fun save(j: JSONObject) = prefs.edit().putString("geminiQuota", j.toString()).apply()

    private fun version(id: String) = Regex("gemini-(\\d+(?:\\.\\d+)?)").find(id)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

    /** Free-tier requests per day, from Google's table (Dec 2026), unless Google told us otherwise. */
    @Synchronized fun dailyLimit(model: String): Int {
        load().optJSONObject("limits")?.optInt(model, -1)?.takeIf { it > 0 }?.let { return it }
        return when {
            "tts" in model -> 10
            "lite" in model && version(model) >= 3.0 -> 500
            else -> 20
        }
    }

    fun perMinute(model: String): Int = when {
        "tts" in model -> 3
        "lite" in model && version(model) >= 3.0 -> 15
        else -> 5
    }

    @Synchronized fun used(model: String): Int = load().getJSONObject("used").optInt(model, 0)

    @Synchronized fun isFull(model: String): Boolean =
        load().getJSONObject("full").optBoolean(model, false) || used(model) >= dailyLimit(model) ||
            load().getJSONObject("skipped").has(model)

    /** Skip [model] until the daily reset (never permanently), remembering Google's reason. */
    @Synchronized fun skipToday(model: String, reason: String) {
        val j = load(); j.getJSONObject("skipped").put(model, reason.take(160)); save(j)
    }

    @Synchronized fun skipReason(model: String): String? = load().getJSONObject("skipped").optString(model, "").ifEmpty { null }

    /** Call before every request: it counts even if Google refuses it. */
    @Synchronized fun record(model: String) {
        val j = load()
        j.getJSONObject("used").put(model, j.getJSONObject("used").optInt(model, 0) + 1)
        save(j)
        recent.getOrPut(model) { ArrayDeque() }.addLast(System.currentTimeMillis())
    }

    /** Google said the daily allowance is used up: remember it (and the real limit) until the reset. */
    @Synchronized fun markFull(model: String) {
        val j = load()
        j.getJSONObject("full").put(model, true)
        val u = j.getJSONObject("used").optInt(model, 0)
        // Only trust a lower limit when it is plausible (a few requests in); never below 3.
        if (u in 3 until dailyLimit(model)) j.getJSONObject("limits").put(model, u)
        save(j)
    }

    private val recent = HashMap<String, ArrayDeque<Long>>()

    /** Free for another request this minute? */
    @Synchronized fun minuteOk(model: String): Boolean {
        val q = recent[model] ?: return true
        val cut = System.currentTimeMillis() - 60_000
        while (q.isNotEmpty() && q.first() < cut) q.removeFirst()
        return q.size < perMinute(model)
    }

    /**
     * Models in the order to try: [preferred] first if the user picked one, then the higher tier
     * (non-Lite) before Lite, and within a tier the model with the largest share of its allowance left.
     */
    fun order(models: List<String>, preferred: String?, skip: Set<String>): List<String> {
        val usable = models.filter { it !in skip && !isFull(it) }
        val ranked = usable.sortedWith(
            compareBy<String> { if ("lite" in it) 1 else 0 }
                .thenBy { used(it).toDouble() / dailyLimit(it) }
                .thenByDescending { version(it) },
        ).sortedBy { if (minuteOk(it)) 0 else 1 }
        return if (preferred != null && preferred in ranked) listOf(preferred) + (ranked - preferred) else ranked
    }

    fun summary(models: List<String>): List<Usage> = models.map { Usage(it, used(it), dailyLimit(it), skipReason(it)) }
}
