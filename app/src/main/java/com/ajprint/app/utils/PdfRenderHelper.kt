package com.ajprint.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor

class PdfRenderHelper(private val context: Context) {
    /**
     * Render pages for the current preview/print pipeline.
     * Note: this API still returns all page bitmaps; large-document lazy rendering is a separate
     * follow-up because the preview adapter currently expects a complete List<Bitmap>.
     */
    fun renderPdfToBitmaps(pfd: ParcelFileDescriptor?): List<Bitmap> {
        if (pfd == null) return emptyList()
        val bitmaps = mutableListOf<Bitmap>()
        val renderer = PdfRenderer(pfd)
        try {
            for (i in 0 until renderer.pageCount) {
                val page = renderer.openPage(i)
                try {
                    val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bitmaps.add(bitmap)
                    } catch (e: Exception) {
                        bitmap.recycle()
                        throw e
                    }
                } finally {
                    page.close()
                }
            }
            return bitmaps
        } catch (e: Exception) {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            throw e
        } finally {
            renderer.close()
        }
    }

    fun generatePreviewBitmap(pfd: ParcelFileDescriptor?, pageIndex: Int): Bitmap? {
        if (pfd == null) return null
        val renderer = PdfRenderer(pfd)
        try {
            if (pageIndex < 0 || pageIndex >= renderer.pageCount) return null
            val page = renderer.openPage(pageIndex)
            try {
                val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return bitmap
                } catch (e: Exception) {
                    bitmap.recycle()
                    throw e
                }
            } finally {
                page.close()
            }
        } finally {
            renderer.close()
        }
    }
}