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
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.utils.PdfRenderHelper
import java.io.FileOutputStream

class PrintPreviewActivity : AppCompatActivity() {

    private var currentPdfUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // setContentView(R.layout.activity_print_preview) // जब आपका UI बन जाए तो इसे अन-कमेंट कर दें

        // जब MainActivity या WhatsApp से फाइल यहाँ आएगी
        currentPdfUri = intent.getParcelableExtra("FILE_URI")
        
        currentPdfUri?.let {
            loadPreview(it)
        }
    }

    // एरर 1 और 2 का फिक्स: Uri को ParcelFileDescriptor में बदलकर pageIndex (0) पास करना
    private fun loadPreview(uri: Uri) {
        try {
            val parcelFileDescriptor = contentResolver.openFileDescriptor(uri, "r")
            val renderer = PdfRenderHelper(this)
            
            // 0 का मतलब है PDF का पहला पेज (First Page) प्रीव्यू के लिए जनरेट करना
            val bitmap = renderer.generatePreviewBitmap(parcelFileDescriptor, 0)
            
            if (bitmap != null) {
                // यहाँ हम इमेज व्यू में फोटो सेट करेंगे
                // previewImageView.setImageBitmap(bitmap)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Preview failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // एरर 3 का फिक्स: मिसिंग printDocument फंक्शन (यह सिस्टम के प्रिंट डायलॉग को ट्रिगर करेगा)
    fun printDocument(uri: Uri) {
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val jobName = "${getString(R.string.app_name)} Document"

        val printAdapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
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
