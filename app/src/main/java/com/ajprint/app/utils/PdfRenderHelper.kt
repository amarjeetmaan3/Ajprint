package com.ajprint.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor

class PdfRenderHelper(private val context: Context) {

    // 1. प्रिंटिंग के लिए सारे पेजेस का हाई-क्वालिटी Bitmap बनाना
    fun renderPdfToBitmaps(pfd: ParcelFileDescriptor?): List<Bitmap> {
        val bitmaps = mutableListOf<Bitmap>()
        if (pfd == null) return bitmaps

        val pdfRenderer = PdfRenderer(pfd)
        val pageCount = pdfRenderer.pageCount

        for (i in 0 until pageCount) {
            val page = pdfRenderer.openPage(i)
            val bitmap = Bitmap.createBitmap(
                page.width * 2, 
                page.height * 2, 
                Bitmap.Config.ARGB_8888
            )
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            bitmaps.add(bitmap)
            page.close()
        }
        pdfRenderer.close()
        return bitmaps
    }

    // 2. स्क्रीन पर प्रीव्यू दिखाने के लिए (PrintPreviewActivity के लिए)
    fun generatePreviewBitmap(pfd: ParcelFileDescriptor?, pageIndex: Int): Bitmap? {
        if (pfd == null) return null
        
        val pdfRenderer = PdfRenderer(pfd)
        if (pageIndex >= pdfRenderer.pageCount) {
            pdfRenderer.close()
            return null
        }
        
        val page = pdfRenderer.openPage(pageIndex)
        val bitmap = Bitmap.createBitmap(
            page.width * 2, 
            page.height * 2, 
            Bitmap.Config.ARGB_8888
        )
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        
        page.close()
        pdfRenderer.close()
        return bitmap
    }
}
