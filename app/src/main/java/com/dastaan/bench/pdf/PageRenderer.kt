package com.dastaan.bench.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri

/** Renders PDF pages to bitmaps with Android's built-in PdfRenderer (no text layer is used). */
class PageRenderer(private val context: Context) {

    fun pageCount(uri: Uri): Int {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open PDF")
        val renderer = PdfRenderer(pfd)
        try {
            return renderer.pageCount
        } finally {
            renderer.close(); pfd.close()
        }
    }

    /** @param pageNumber 1-based page number, as printed in the PDF viewer. */
    fun render(uri: Uri, pageNumber: Int, dpi: Int = 300): Bitmap {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open PDF")
        val renderer = PdfRenderer(pfd)
        try {
            require(pageNumber in 1..renderer.pageCount) { "Page $pageNumber out of range 1..${renderer.pageCount}" }
            val page = renderer.openPage(pageNumber - 1)
            try {
                val scale = dpi / 72f
                val bmp = Bitmap.createBitmap(
                    (page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888
                )
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                return bmp
            } finally {
                page.close()
            }
        } finally {
            renderer.close(); pfd.close()
        }
    }
}
