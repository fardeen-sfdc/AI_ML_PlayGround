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
    private val workDir: java.io.File,
    private val imageSide: Int = 1024,
    /** Read with understanding: each band sees the book title and the text read so far. */
    private val understand: Boolean = false,
    private val title: String = "",
    /** For tests: read only the first N bands. */
    private val maxBands: Int = Int.MAX_VALUE,
) : OcrEngine {
    override val name = "Gemma vision, $linesPerBand lines/band"

    var lastBandCount = 0
        private set
    val lastStops = mutableListOf<String>()

    override suspend fun recognize(page: Bitmap): String {
        val text = Layout.cropToText(page)
        val bands = Layout.bands(text, linesPerBand).take(maxBands)
        lastBandCount = bands.size
        lastStops.clear()
        workDir.mkdirs()
        val out = StringBuilder()
        // With one line per band, taller lines are headings (bigger print): mark them for the Director.
        val medianH = bands.map { it.height }.sorted().getOrElse(bands.size / 2) { 0 }
        bands.forEachIndexed { i, band ->
            val img = Layout.fit(Layout.padToSquare(band), imageSide)
            val f = java.io.File(workDir, "band_$i.png")
            f.outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val prompt = if (understand) contextPrompt(title, out.toString()) else PROMPT
            val g = gemma.generate(prompt, f, maxChars = 1500, timeoutMs = 120_000)
            lastStops += g.stop
            var t = clean(g.text)
            if (understand) {
                // Drop any line the model copied from the context instead of reading the image.
                val seen = out.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                t = t.lines().filterNot { it.trim() in seen }.joinToString("\n").trim()
            }
            val heading = linesPerBand == 1 && medianH > 0 && band.height > medianH * 1.35 && t.length < 60
            out.append(if (heading) "# " + t.replace('\n', ' ') else t).append('\n')
        }
        return out.toString().trim()
    }

    private fun clean(s: String) = com.dastaan.bench.text.UrduText.cleanScript(s)
        .replace("```", "")
        .lines()
        .filterNot { it.trim().startsWith("Here", ignoreCase = true) }
        .joinToString("\n")
        .trim()

    companion object {
        /**
         * Reading with understanding: the model sees what came just before, so an unclear word is
         * read as the word that fits the sentence, and it punctuates as it goes.
         */
        fun contextPrompt(title: String, soFar: String): String {
            val before = soFar.trim().lines().filter { it.isNotBlank() }.takeLast(3).joinToString("\n")
            return buildString {
                append("You are reading a printed Urdu book")
                if (title.isNotBlank()) append(" titled \"").append(title).append("\"")
                append(" aloud, a few lines at a time.\n")
                if (before.isNotBlank()) append("The text just before these lines is:\n").append(before).append("\n\n")
                append("Write the Urdu and Arabic text in this image, line by line, right to left, top to bottom. ")
                append("Understand what each sentence says: where a letter, dot or word is hard to see, write the word ")
                append("the author must have printed so that the sentence makes sense, and never join two words into one. ")
                append("Put ۔ where a sentence ends and ، where a reader would pause. ")
                append("Keep Arabic exactly as printed, with diacritics. ")
                append("Output only the text of this image: do not repeat the text before it, translate, explain or add anything.")
            }
        }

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
