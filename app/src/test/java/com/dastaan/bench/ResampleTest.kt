package com.dastaan.bench

import com.dastaan.bench.ocr.Resample
import org.junit.Assert.assertTrue
import org.junit.Test

/** Expected values come from Pillow 10 (Image.resize) on the same random images. */
class ResampleTest {
    private fun ints(s: String) = s.split(", ").map { it.trim().toInt() }.toIntArray()
    private fun maxDiff(a: IntArray, b: IntArray) = a.indices.maxOf { kotlin.math.abs(a[it] - b[it]) }

    private val src1 = ints("241, 160, 175, 229, 148, 198, 213, 57, 14, 76, 72, 223, 233, 1, 127, 210, 33, 204, 30, 119, 209, 77, 87, 71, 184, 65, 253, 113, 122, 129, 149, 141, 130, 254, 206, 202, 179, 159, 87, 253, 119, 55, 216, 41, 219, 156, 29, 11, 113, 9, 36, 131, 248, 119, 206, 234, 210, 161, 112, 131, 68, 127, 97, 63, 254, 3, 24, 49, 248, 177, 225, 51, 184, 94, 125, 0, 158, 212, 169, 39, 136, 68, 247, 225, 47, 130, 240, 216, 181, 163, 10, 189, 121, 23, 62, 138, 186, 129, 156, 223, 175, 92, 164, 153, 27, 15, 169, 99, 153, 82, 57, 38, 97, 208, 102, 97, 147, 250, 100, 151, 112, 154, 114, 163, 140, 173, 244, 38, 143, 112, 91, 61, 13, 103, 211, 24, 103, 247, 243, 55, 1, 171, 3, 76, 127, 223, 23, 169, 136, 33, 216, 216, 123, 241, 155, 231, 245, 145, 71, 37, 144")
    private val src2 = ints("49, 192, 237, 62, 141, 12, 46, 96, 226, 248, 164, 149, 145, 15, 96, 251, 105, 54, 61, 182, 9, 248, 224, 145, 119, 194, 140, 122, 82, 114, 192, 14, 6, 184, 95, 205, 7, 232, 31, 106, 247, 27, 168, 186, 109, 20, 134, 110, 223, 174, 88, 14, 151, 71, 175, 221, 90, 231, 132, 135, 195, 202, 232, 255, 38, 105, 238, 78, 1, 147, 192, 190, 207, 164, 35, 216, 107, 216, 208, 248, 3, 221, 160, 124, 203, 243, 131, 22, 185, 59, 57, 49, 50, 232, 92, 27, 45, 101, 88, 79, 242, 221, 146, 252, 87, 35, 69, 22, 243, 56, 113, 51, 250, 40, 131, 243, 133")

    @Test fun bicubicShrinkMatchesPillow() {
        val out = Resample.resize(src1, 23, 7, 9, 3, Resample.Filter.BICUBIC)
        val pil = ints("134, 148, 147, 123, 191, 133, 136, 114, 130, 103, 107, 134, 179, 125, 129, 126, 125, 120, 122, 115, 134, 141, 136, 133, 125, 124, 117")
        assertTrue(maxDiff(out, pil) <= 1)
    }

    @Test fun bilinearShrinkMatchesPillow() {
        val out = Resample.resize(src2, 13, 9, 5, 4, Resample.Filter.BILINEAR)
        val pil = ints("126, 112, 88, 178, 149, 133, 137, 103, 163, 126, 146, 127, 170, 147, 146, 98, 106, 110, 141, 167")
        assertTrue(maxDiff(out, pil) <= 1)
    }

    @Test fun bicubicGrowKeepsRangeAndSize() {
        val out = Resample.resize(src2, 13, 9, 20, 30, Resample.Filter.BICUBIC)
        assertTrue(out.size == 600 && out.all { it in 0..255 })
        // first row from Pillow
        val pil = ints("42, 116, 214, 245, 161, 56, 134, 107, 5, 14, 50, 103, 184, 242, 252, 202, 158, 154, 144, 139")
        assertTrue(maxDiff(out.copyOfRange(0, 20), pil) <= 1)
    }
}
