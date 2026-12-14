package com.dastaan.bench.cloud

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Minimal Gemini API client (generativelanguage.googleapis.com), using the user's own API key. */
class GeminiClient(private val apiKey: String) {

    class DailyLimit(message: String) : IOException(message)
    class ApiError(val code: Int, message: String) : IOException(message)
    class Busy(message: String) : IOException(message)
    /** The model has no free allowance at all on this key ("limit: 0"). */
    class NoFreeTier(message: String) : IOException(message)

    data class Model(val id: String, val displayName: String)
    data class Reply(val text: String, val inputTokens: Int, val outputTokens: Int, val model: String)

    private val base = "https://generativelanguage.googleapis.com/v1beta"

    private fun call(method: String, path: String, body: String?, timeoutMs: Int = 240_000): Pair<Int, String> {
        val c = URL("$base/$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20_000
        c.readTimeout = timeoutMs
        c.setRequestProperty("x-goog-api-key", apiKey)
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return code to text
    }

    /** Text models this key can use, best first (newest Pro, then newest Flash). */
    suspend fun models(): List<Model> = withContext(Dispatchers.IO) {
        val (code, text) = call("GET", "models?pageSize=1000", null, 30_000)
        if (code !in 200..299) throw ApiError(code, errorMessage(text))
        val arr = JSONObject(text).optJSONArray("models") ?: JSONArray()
        val out = ArrayList<Model>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val id = m.getString("name").removePrefix("models/")
            val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
            if ("generateContent" !in methods) continue
            if (!id.startsWith("gemini")) continue
            if (listOf("tts", "image", "embedding", "live", "audio", "robotics", "computer", "transcribe", "omni", "banana", "genie", "lyria", "decision", "research").any { it in id.lowercase() }) continue
            out += Model(id, m.optString("displayName", id))
        }
        // Newest first; "Lite" models last (lower quality, but a large free allowance).
        out.sortedWith(compareBy<Model> { if ("lite" in it.id) 1 else 0 }.thenByDescending { version(it.id) }.thenBy { it.id.length })
    }

    /** Speech models (Gemini TTS) this key can use, newest first, Lite last. */
    suspend fun speechModels(): List<String> = withContext(Dispatchers.IO) {
        val (code, text) = call("GET", "models?pageSize=1000", null, 30_000)
        if (code !in 200..299) throw ApiError(code, errorMessage(text))
        val arr = JSONObject(text).optJSONArray("models") ?: JSONArray()
        (0 until arr.length()).map { arr.getJSONObject(it).getString("name").removePrefix("models/") }
            .filter { it.startsWith("gemini") && "tts" in it && "pro" !in it }
            .sortedWith(compareBy<String> { if ("lite" in it) 1 else 0 }.thenByDescending { version(it) })
    }

    /**
     * Gemini TTS: speaks [prompt] (directions + text) with a prebuilt voice.
     * Returns 16-bit mono samples at 24 kHz.
     */
    /** Newer speech models take verbatim text with per-part style metadata (Gemini 3.8 TTS and later). */
    fun usesSpeechMetadata(model: String) = version(model) >= 3.8

    suspend fun speak(model: String, voice: String, speech: GeminiVoice.Speech): ShortArray = withContext(Dispatchers.IO) {
        val body = if (usesSpeechMetadata(model)) {
            val parts = JSONArray()
            speech.lines.forEach { (text, style) ->
                parts.put(JSONObject().put("text", text).put("speech_metadata", JSONObject().put("style", style)))
            }
            JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("voice", voice)))).toString()
        } else {
            JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", speech.legacyPrompt)))))
                .put("generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                        .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))))).toString()
        }
        var attempt = 0
        while (true) {
            attempt++
            val (code, text) = try { call("POST", "models/$model:generateContent", body, 300_000) } catch (e: IOException) {
                if (attempt >= 3) throw e
                delay(5_000L * attempt); continue
            }
            if (code in 200..299) {
                val j = JSONObject(text)
                val cand = j.optJSONArray("candidates")?.optJSONObject(0)
                fun why(): String {
                    val reason = cand?.optString("finishReason").orEmpty().ifEmpty { j.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty() }
                    val said = cand?.optJSONObject("content")?.optJSONArray("parts")?.let { ps ->
                        (0 until ps.length()).joinToString(" ") { ps.getJSONObject(it).optString("text", "") }
                    }.orEmpty().trim().take(120)
                    return "no audio from $model (reason: ${reason.ifEmpty { "none given" }}${if (said.isNotEmpty()) "; it replied: $said" else ""})"
                }
                val parts = cand?.optJSONObject("content")?.optJSONArray("parts") ?: throw ApiError(200, why())
                val out = java.io.ByteArrayOutputStream()
                for (i in 0 until parts.length()) {
                    val d = parts.getJSONObject(i).optJSONObject("inlineData") ?: parts.getJSONObject(i).optJSONObject("inline_data") ?: continue
                    out.write(Base64.decode(d.getString("data"), Base64.DEFAULT))
                }
                val bytes = out.toByteArray()
                if (bytes.size < 4800) throw ApiError(200, why())
                val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                return@withContext ShortArray(bb.remaining()).also { bb.get(it) }
            }
            val msg = errorMessage(text)
            when {
                code == 429 && isZeroFree(text) -> throw NoFreeTier(msg)
                code == 429 && isDaily(text) -> throw DailyLimit(msg)
                code == 429 && attempt < 3 -> delay(retryDelayMs(text) ?: (20_000L * attempt))
                code == 503 || code == 500 -> throw Busy(msg)
                else -> throw ApiError(code, msg)
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    private fun version(id: String): Double =
        Regex("gemini-(\\d+(?:\\.\\d+)?)").find(id)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

    private fun errorMessage(text: String): String =
        runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault(text.take(300))

    /** Sends a prompt plus JPEG images. Waits and retries on per-minute limits and overload. */
    suspend fun generate(model: String, prompt: String, jpegs: List<ByteArray>): Reply = withContext(Dispatchers.IO) {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        for (j in jpegs) parts.put(JSONObject().put("inline_data", JSONObject()
            .put("mime_type", "image/jpeg").put("data", Base64.encodeToString(j, Base64.NO_WRAP))))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts))).toString()
        var attempt = 0
        while (true) {
            attempt++
            val (code, text) = try { call("POST", "models/$model:generateContent", body) } catch (e: IOException) {
                if (attempt >= 4) throw e
                delay(5_000L * attempt); continue
            }
            if (code in 200..299) return@withContext parse(text, model)
            val msg = errorMessage(text)
            when {
                code == 429 && isZeroFree(text) -> throw NoFreeTier(msg)
                code == 429 && isDaily(text) -> throw DailyLimit(msg)
                // Per-minute limit: wait as told (at most twice).
                code == 429 && attempt < 3 -> delay(retryDelayMs(text) ?: (15_000L * attempt))
                // Overloaded: do not retry here, every refused request still counts against the
                // free daily allowance. The caller moves on to another model.
                code == 503 || code == 500 -> throw Busy(msg)
                else -> throw ApiError(code, msg)
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    /** Daily allowance used up, or a model with no free allowance at all ("limit: 0"). */
    /** quotaIds of the violated limits, from the structured error details. */
    private fun violatedQuotas(text: String): List<String> = runCatching {
        val det = JSONObject(text).getJSONObject("error").optJSONArray("details") ?: JSONArray()
        val ids = ArrayList<String>()
        for (i in 0 until det.length()) {
            val v = det.getJSONObject(i).optJSONArray("violations") ?: continue
            for (k in 0 until v.length()) ids += v.getJSONObject(k).optString("quotaId")
        }
        ids
    }.getOrDefault(emptyList())

    private fun isDaily(text: String): Boolean {
        val ids = violatedQuotas(text)
        return if (ids.isNotEmpty()) ids.any { "PerDay" in it } else text.contains("per day", ignoreCase = true)
    }

    /** A free-tier quota of zero for this model (e.g. Pro on a free key): only from the violated free-tier quota. */
    private fun isZeroFree(text: String): Boolean {
        val ids = violatedQuotas(text)
        return ids.isNotEmpty() && ids.all { "FreeTier" in it } && Regex("limit:\\s*0\\b").containsMatchIn(text) &&
            !text.contains("PerMinute", ignoreCase = true)
    }

    private fun retryDelayMs(text: String): Long? =
        Regex("\"retryDelay\"\\s*:\\s*\"(\\d+(?:\\.\\d+)?)s\"").find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toLong() + 1_000 }

    private fun parse(text: String, model: String): Reply {
        val j = JSONObject(text)
        val sb = StringBuilder()
        val cands = j.optJSONArray("candidates") ?: JSONArray()
        if (cands.length() > 0) {
            val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                if (p.optBoolean("thought", false)) continue
                sb.append(p.optString("text", ""))
            }
        }
        if (sb.isBlank()) {
            val reason = j.optJSONObject("promptFeedback")?.optString("blockReason")
                ?: cands.optJSONObject(0)?.optString("finishReason") ?: "empty reply"
            throw ApiError(200, "Gemini returned no text ($reason)")
        }
        val u = j.optJSONObject("usageMetadata")
        return Reply(sb.toString(), u?.optInt("promptTokenCount") ?: 0, u?.optInt("candidatesTokenCount") ?: 0, model)
    }
}
