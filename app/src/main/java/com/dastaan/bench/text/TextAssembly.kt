package com.dastaan.bench.text

/**
 * Turns OCR output (one printed line per text line) into natural reading units:
 * drops page numbers, keeps headings separate, and joins lines that were only wrapped by the page width,
 * so the voice doesn't pause in the middle of a sentence.
 *
 * Lines starting with "# " are headings marked by the OCR stage (taller print).
 */
object TextAssembly {

    private val pageNumber = Regex("^[\\s\\d۰-۹٠-٩\\-–]+$")
    private val sentenceEnd = Regex("[۔؟!:.?]\\s*$")
    private val listStart = Regex("^\\s*(?:[ivx]+\\s*[-–)]|\\d+\\s*[-–)]|[۰-۹]+\\s*[-–)]|[-•])", RegexOption.IGNORE_CASE)

    fun isHeadingMark(line: String) = line.startsWith("# ")

    private fun startsBlock(line: String) =
        isHeadingMark(line) || line.startsWith("مسئلہ") || listStart.containsMatchIn(line) || UrduText.isArabicPassage(line)

    fun assemble(ocr: String): String {
        val lines = ocr.lines().map { it.trim() }.filter { it.isNotEmpty() && !pageNumber.matches(it) }
        val out = mutableListOf<String>()
        for (line in lines) {
            val prev = out.lastOrNull()
            val canJoin = prev != null &&
                !isHeadingMark(prev) &&
                prev.length >= 45 &&            // a short unpunctuated line is a heading, not a wrapped line
                !sentenceEnd.containsMatchIn(prev) &&
                !startsBlock(line) &&
                UrduText.isArabicPassage(prev) == UrduText.isArabicPassage(line)
            if (canJoin) out[out.lastIndex] = "$prev $line" else out += line
        }
        return out.joinToString("\n")
    }
}
