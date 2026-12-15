package com.ajprint.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.ajprint.app.printing.core.PrintDocumentMetadata
import com.ajprint.app.printing.core.PrintDocumentSource
import com.ajprint.app.printing.core.RenderTarget
import kotlin.math.max
import kotlin.math.sqrt

/**
 * PDF rendering with explicit DPI and a pixel budget to avoid retaining
 * enormous bitmaps for long documents. Original PDF bytes should be passed
 * through to an IPP printer when the printer advertises application/pdf.
 */
class PdfRenderHelper(private val context: Context) {
    companion object {
        const val DEFAULT_RENDER_DPI = 150
        const val PREVIEW_DPI = 120
        const val DEFAULT_MAX_PIXELS = 4_000_000L
    }

    /**
     * Compatibility API for the current preview adapter. Pages are rendered
     * at bounded resolution; use openDocumentSource() for page-at-a-time work.
     */
    fun renderPdfToBitmaps(
        pfd: ParcelFileDescriptor?,
        dpi: Int = DEFAULT_RENDER_DPI,
        maxPixelsPerPage: Long = DEFAULT_MAX_PIXELS,
        maxTotalPixels: Long = 24_000_000L
    ): List<Bitmap> {
        if (pfd == null) return emptyList()
        require(dpi in 72..600)
        require(maxPixelsPerPage >= 250_000L)
        require(maxTotalPixels >= maxPixelsPerPage)
        val source = PdfPrintDocumentSource(pfd, maxPixelsPerPage)
        val bitmaps = mutableListOf<Bitmap>()
        var renderedPixels = 0L
        try {
            for (index in 0 until source.pageCount) {
                val bitmap = source.renderPage(index, RenderTarget(dpi, dpi))
                val pagePixels = bitmap.width.toLong() * bitmap.height
                if (renderedPixels + pagePixels > maxTotalPixels) {
                    bitmap.recycle()
                    throw IllegalStateException(
                        "PDF बहुत बड़ा है। कृपया छोटे हिस्सों में प्रिंट करें; सुरक्षित सीमा $maxTotalPixels pixels है।"
                    )
                }
                renderedPixels += pagePixels
                bitmaps.add(bitmap)
            }
            return bitmaps
        } catch (e: Exception) {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            throw e
        } finally {
            source.close()
        }
    }

    /** Opens a lazy, one-page-at-a-time PDF source for streaming print pipelines. */
    fun openDocumentSource(
        pfd: ParcelFileDescriptor,
        maxPixelsPerPage: Long = DEFAULT_MAX_PIXELS
    ): PrintDocumentSource = PdfPrintDocumentSource(pfd, maxPixelsPerPage)

    fun generatePreviewBitmap(
        pfd: ParcelFileDescriptor?,
        pageIndex: Int,
        maxPixels: Long = 2_000_000L
    ): Bitmap? {
        if (pfd == null) return null
        val source = PdfPrintDocumentSource(pfd, maxPixels)
        return try {
            if (pageIndex !in 0 until source.pageCount) null
            else source.renderPage(pageIndex, RenderTarget(PREVIEW_DPI, PREVIEW_DPI))
        } finally {
            source.close()
        }
    }

    private class PdfPrintDocumentSource(
        pfd: ParcelFileDescriptor,
        private val maxPixelsPerPage: Long
    ) : PrintDocumentSource {
        private val renderer = PdfRenderer(pfd)
        override val pageCount: Int get() = renderer.pageCount
        override val metadata = PrintDocumentMetadata(sourceMimeType = "application/pdf")
        private var closed = false

        @Synchronized
        override fun renderPage(pageIndex: Int, target: RenderTarget): Bitmap {
            check(!closed) { "PDF source is closed" }
            require(pageIndex in 0 until renderer.pageCount) { "PDF page index is out of range" }
            val page = renderer.openPage(pageIndex)
            try {
                val requestedWidth = max(1, (page.width * target.dpiX / 72f).toInt())
                val requestedHeight = max(1, (page.height * target.dpiY / 72f).toInt())
                val requestedPixels = requestedWidth.toLong() * requestedHeight.toLong()
                val budgetScale = if (requestedPixels > maxPixelsPerPage) {
                    sqrt(maxPixelsPerPage.toDouble() / requestedPixels).toFloat()
                } else 1f
                val width = max(1, (requestedWidth * budgetScale).toInt())
                val height = max(1, (requestedHeight * budgetScale).toInt())
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    return bitmap
                } catch (e: Exception) {
                    bitmap.recycle()
                    throw e
                }
            } finally {
                page.close()
            }
        }

        @Synchronized
        override fun close() {
            if (!closed) {
                closed = true
                renderer.close()
            }
        }
    }
}
