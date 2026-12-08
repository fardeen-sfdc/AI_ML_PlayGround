package com.dastaan.bench.llm

import android.content.Context
import android.os.SystemClock
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.File

/** Result of one generation, with why it stopped. */
data class Generation(val text: String, val ms: Long, val stop: String)

/**
 * One on-device Gemma model in .litertlm format (Gemma 4 E2B/E4B or Gemma 3n), run with LiteRT-LM,
 * Google's current on-device LLM runtime. Used for OCR (image + text) and the Director (text).
 * LiteRT-LM applies the model's own chat template, so prompts are plain text.
 */
class GemmaEngine(private val context: Context) : Closeable {

    private var engine: Engine? = null
    var loadedPath: String? = null
        private set
    var lastLoadMs: Long = 0
        private set

    val isLoaded get() = engine != null

    fun load(modelPath: String, useGpu: Boolean) {
        close()
        require(modelPath.endsWith(".litertlm")) {
            "This version needs a .litertlm model (e.g. gemma-4-E2B-it.litertlm), not ${File(modelPath).name}"
        }
        val t0 = SystemClock.elapsedRealtime()
        val config = EngineConfig(
            modelPath = modelPath,
            backend = if (useGpu) Backend.GPU() else Backend.CPU(),
            visionBackend = if (useGpu) Backend.GPU() else Backend.CPU(),
            cacheDir = context.cacheDir.path,
        )
        val e = Engine(config)
        e.initialize()
        engine = e
        loadedPath = modelPath
        lastLoadMs = SystemClock.elapsedRealtime() - t0
    }

    /**
     * Runs one prompt in a fresh conversation, streaming, and stops early on a timeout,
     * a length cap or a degenerate repeating output.
     */
    suspend fun generate(
        prompt: String,
        imageFile: File? = null,
        maxChars: Int = 6000,
        timeoutMs: Long = 180_000,
    ): Generation {
        val e = engine ?: error("Gemma model not loaded")
        val t0 = SystemClock.elapsedRealtime()
        val out = StringBuilder()
        var stop = "done"
        val convConfig = ConversationConfig(
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
        )
        e.createConversation(convConfig).use { conversation ->
            val contents = if (imageFile != null) {
                Contents.of(Content.ImageFile(imageFile.absolutePath), Content.Text(prompt))
            } else {
                Contents.of(Content.Text(prompt))
            }
            val finished = withTimeoutOrNull(timeoutMs) {
                conversation.sendMessageAsync(contents)
                    .takeWhile {
                        out.append(it.toString())
                        when {
                            out.length > maxChars -> { stop = "length cap"; false }
                            Degeneration.isLooping(out) -> { stop = "repetition"; false }
                            else -> true
                        }
                    }
                    .collect { }
                true
            }
            if (finished == null) stop = "timeout"
        }
        return Generation(out.toString().trim(), SystemClock.elapsedRealtime() - t0, stop)
    }

    override fun close() {
        engine?.close()
        engine = null
        loadedPath = null
    }
}

/** Detects outputs stuck repeating a short pattern, like "N) N) N) …". */
object Degeneration {
    fun isLooping(s: CharSequence, window: Int = 160): Boolean {
        if (s.length < window) return false
        val tail = s.subSequence(s.length - window, s.length).toString()
        for (p in 1..16) {
            val unit = tail.substring(tail.length - p)
            var reps = 0
            var i = tail.length
            while (i - p >= 0 && tail.regionMatches(i - p, unit, 0, p)) { reps++; i -= p }
            if (reps * p >= window * 0.9) return true
        }
        return false
    }
}
