package com.ajprint.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream

class PdfRenderHelper(private val context: Context) {

    // यह फंक्शन PDF के पहले पेज को Bitmap (फोटो) में बदलता है ताकि उसे Preview स्क्रीन पर दिखाया जा सके।
    fun generatePreviewBitmap(uri: Uri): Bitmap? {
        return try {
            val fileDescriptor: ParcelFileDescriptor? = context.contentResolver.openFileDescriptor(uri, "r")
            if (fileDescriptor != null) {
                val pdfRenderer = PdfRenderer(fileDescriptor)
                val page = pdfRenderer.openPage(0) // पहला पेज
                
                // क्वालिटी के लिए A4 साइज़ (लगभग 800x1131)
                val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                
                page.close()
                pdfRenderer.close()
                fileDescriptor.close()
                
                bitmap
            } else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
