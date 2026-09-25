package com.ajprint.app

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.utils.PdfRenderHelper
import java.io.FileOutputStream

class PrintPreviewActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_preview) // प्रीव्यू डिज़ाइन सेट किया

        // MainActivity से भेजी गई फाइल का URI लिया
        val uriString = intent.getStringExtra("FILE_URI")
        
        if (uriString != null) {
            val fileUri = Uri.parse(uriString)
            loadPreview(fileUri)
            
            // PRINT बटन का क्लिक
            findViewById<Button>(R.id.btnPrint).setOnClickListener {
                printDocument(fileUri)
            }
        } else {
            Toast.makeText(this, "फाइल नहीं मिली", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun loadPreview(uri: Uri) {
        try {
            val parcelFileDescriptor = contentResolver.openFileDescriptor(uri, "r")
            val renderer = PdfRenderHelper(this)
            val bitmap = renderer.generatePreviewBitmap(parcelFileDescriptor, 0)
            
            if (bitmap != null) {
                // स्क्रीन पर PDF सेट कर रहे हैं
                findViewById<ImageView>(R.id.previewImageView).setImageBitmap(bitmap)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "प्रीव्यू फेल: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun printDocument(uri: Uri) {
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val jobName = "AJ_Print_Document"

        val printAdapter = object : PrintDocumentAdapter() {
            override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?, cancellationSignal: CancellationSignal?, callback: LayoutResultCallback?, extras: Bundle?) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(jobName).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor?, cancellationSignal: CancellationSignal?, callback: WriteResultCallback?) {
                try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destination?.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (cancellationSignal?.isCanceled == true) {
                        callback?.onWriteCancelled()
                    } else {
                        callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    }
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, printAdapter, PrintAttributes.Builder().build())
    }
}
