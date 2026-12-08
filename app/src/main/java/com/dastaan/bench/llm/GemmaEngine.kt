package com.dastaan.bench.llm

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.genai.llminference.GraphOptions
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.Closeable

/**
 * One on-device Gemma model (MediaPipe .task file), used for both OCR (with an image) and the Director (text only).
 * Only one model is kept in memory at a time.
 */
class GemmaEngine(private val context: Context) : Closeable {

    private var llm: LlmInference? = null
    var loadedPath: String? = null
        private set
    var lastLoadMs: Long = 0
        private set

    val isLoaded get() = llm != null

    fun load(modelPath: String, useGpu: Boolean, maxTokens: Int = 4096) {
        close()
        val t0 = SystemClock.elapsedRealtime()
        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(modelPath)
            .setMaxTokens(maxTokens)
            .setMaxNumImages(1)
            .setPreferredBackend(if (useGpu) LlmInference.Backend.GPU else LlmInference.Backend.CPU)
            .build()
        llm = LlmInference.createFromOptions(context, options)
        loadedPath = modelPath
        lastLoadMs = SystemClock.elapsedRealtime() - t0
    }

    /** Runs one prompt in a fresh session (no chat history), greedy decoding. */
    fun generate(prompt: String, image: Bitmap? = null): String {
        val engine = llm ?: error("Gemma model not loaded")
        val builder = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTopK(1)
            .setTemperature(0.0f)
        if (image != null) {
            builder.setGraphOptions(GraphOptions.builder().setEnableVisionModality(true).build())
        }
        val session = LlmInferenceSession.createFromOptions(engine, builder.build())
        try {
            session.addQueryChunk(prompt)
            if (image != null) session.addImage(BitmapImageBuilder(image).build())
            return session.generateResponse()
        } finally {
            session.close()
        }
    }

    override fun close() {
        llm?.close()
        llm = null
        loadedPath = null
    }
}
