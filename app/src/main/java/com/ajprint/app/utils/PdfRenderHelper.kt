package com.ajprint.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor

class PdfRenderHelper(private val context: Context) {

    fun renderPdfToBitmaps(pfd: ParcelFileDescriptor?): List<Bitmap> {
        val bitmaps = mutableListOf<Bitmap>()
        if (pfd == null) return bitmaps

        val pdfRenderer = PdfRenderer(pfd)
        val pageCount = pdfRenderer.pageCount

        for (i in 0 until pageCount) {
            val page = pdfRenderer.openPage(i)
            
            // A4 साइज़ (300 DPI) के हिसाब से हाई-क्वालिटी Bitmap बनाना
            val bitmap = Bitmap.createBitmap(
                page.width * 2, 
                page.height * 2, 
                Bitmap.Config.ARGB_8888
            )
            
            // बैकग्राउंड सफेद रखना (वरना प्रिंटर पूरा पेज काला कर देगा)
            bitmap.eraseColor(Color.WHITE)
            
            // PDF को Bitmap पर छापना
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            bitmaps.add(bitmap)
            
            page.close()
        }
        pdfRenderer.close()
        return bitmaps
    }
}
