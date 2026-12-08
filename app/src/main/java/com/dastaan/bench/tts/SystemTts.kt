package com.dastaan.bench.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Android's built-in TTS engine (Google voices if installed), rendering to WAV files offline. */
class SystemTts(context: Context) {

    private val ready = CompletableDeferred<Boolean>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready.complete(status == TextToSpeech.SUCCESS)
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                utteranceId?.let { pending.remove(it)?.complete(true) }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let { pending.remove(it)?.complete(false) }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                utteranceId?.let { pending.remove(it)?.complete(false) }
            }
        })
    }

    suspend fun awaitReady(): Boolean = ready.await()

    val engineName: String get() = tts.defaultEngine ?: "unknown"

    /** Installed voices for the given language codes (ur, hi, ar). */
    fun voices(languages: Set<String>): List<Voice> =
        (tts.voices ?: emptySet()).filter { it.locale.language in languages }.sortedBy { it.name }

    fun describe(v: Voice): String {
        val offline = if (v.isNetworkConnectionRequired) "needs internet" else "offline"
        val installed = if (v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true) ", not installed" else ""
        return "${v.name} (${v.locale.toLanguageTag()}, quality ${v.quality}, $offline$installed)"
    }

    /** Synthesises [text] to a WAV file. Returns false on failure or timeout. */
    suspend fun synthesize(text: String, voice: Voice?, fallbackLocale: Locale, p: Prosody, out: File): Boolean {
        if (voice != null) tts.voice = voice else tts.language = fallbackLocale
        tts.setSpeechRate(p.rate)
        tts.setPitch(p.pitch)
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        pending[id] = done
        val result = tts.synthesizeToFile(text, Bundle(), out, id)
        if (result != TextToSpeech.SUCCESS) {
            pending.remove(id)
            return false
        }
        return withTimeoutOrNull(180_000) { done.await() } ?: false
    }

    fun shutdown() = tts.shutdown()

    companion object {
        val maxInputLength: Int get() = TextToSpeech.getMaxSpeechInputLength()
    }
}
