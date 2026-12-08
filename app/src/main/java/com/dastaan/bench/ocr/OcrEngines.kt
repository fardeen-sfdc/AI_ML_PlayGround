package com.dastaan.bench.ocr

import android.graphics.Bitmap
import com.dastaan.bench.llm.GemmaEngine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.tasks.await

/** Stage 2 interface: one page image in, text out. */
interface OcrEngine {
    val name: String
    suspend fun recognize(page: Bitmap): String
}

/** Urdu/Arabic OCR: crop, cut into line bands, ask on-device Gemma to transcribe each band. */
class GemmaVisionOcr(
    private val gemma: GemmaEngine,
    private val linesPerBand: Int,
    private val imageSide: Int = 1024,
) : OcrEngine {
    override val name = "Gemma vision, $linesPerBand lines/band"

    var lastBandCount = 0
        private set

    override suspend fun recognize(page: Bitmap): String {
        val text = Layout.cropToText(page)
        val bands = Layout.bands(text, linesPerBand)
        lastBandCount = bands.size
        return bands.joinToString("\n") { band ->
            val img = Layout.fit(Layout.padToSquare(band), imageSide)
            clean(gemma.generate(PROMPT, img))
        }
    }

    private fun clean(s: String) = s
        .replace("```", "")
        .lines()
        .filterNot { it.trim().startsWith("Here", ignoreCase = true) }
        .joinToString("\n")
        .trim()

    companion object {
        const val PROMPT =
            "Transcribe all the Urdu and Arabic text in this image exactly as printed, line by line, " +
            "in reading order (right to left, top to bottom). Output only the text, in Unicode script. " +
            "Keep Arabic diacritics. Do not translate, explain, summarise or add anything."
    }
}

/** Hindi OCR with ML Kit's on-device Devanagari model. */
class MlKitDevanagariOcr : OcrEngine {
    override val name = "ML Kit Devanagari"
    private val client = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())

    override suspend fun recognize(page: Bitmap): String {
        val cropped = Layout.cropToText(page)
        return client.process(InputImage.fromBitmap(cropped, 0)).await().text
    }
}
