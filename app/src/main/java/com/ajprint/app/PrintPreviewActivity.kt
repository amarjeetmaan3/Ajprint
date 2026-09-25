package com.ajprint.app

import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine
import com.ajprint.app.utils.PdfRenderHelper

class PrintPreviewActivity : AppCompatActivity() {

    private var lastPrinterIp: String? = null // डिस्कवर हुआ WiFi प्रिंटर (आगे प्रिंटर-सिलेक्शन UI से आएगा)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_preview)

        val uriString = intent.getStringExtra("FILE_URI")
        if (uriString != null) {
            val fileUri = Uri.parse(uriString)
            loadPreview(fileUri)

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
            val pfd = contentResolver.openFileDescriptor(uri, "r")
            val renderer = PdfRenderHelper(this)
            val bitmap = renderer.generatePreviewBitmap(pfd, 0)
            bitmap?.let { findViewById<ImageView>(R.id.previewImageView).setImageBitmap(it) }
        } catch (e: Exception) {
            Toast.makeText(this, "प्रीव्यू फेल: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * अब ये सीधे हमारे अपने engines को कॉल करता है —
     * Android के System Print Dialog (PrintManager) पर कोई निर्भरता नहीं है।
     */
    private fun printDocument(uri: Uri) {
        val pfd = contentResolver.openFileDescriptor(uri, "r")
        val bitmaps = PdfRenderHelper(this).renderPdfToBitmaps(pfd)

        if (bitmaps.isEmpty()) {
            Toast.makeText(this, "प्रिंट के लिए कुछ नहीं मिला", Toast.LENGTH_SHORT).show()
            return
        }

        val usbDevice = UsbOtgPrintEngine(this).findPrinterDevice()

        when {
            usbDevice != null -> {
                UsbOtgPrintEngine(this).requestPermissionAndPrint(usbDevice, bitmaps) { success, error ->
                    runOnUiThread {
                        val msg = if (success) "USB प्रिंटर को भेज दिया" else "प्रिंट फेल: $error"
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            lastPrinterIp != null -> {
                WifiPrintEngine(this).printBitmaps(bitmaps, lastPrinterIp!!) { success, error ->
                    runOnUiThread {
                        val msg = if (success) "WiFi प्रिंटर को भेज दिया" else "प्रिंट फेल: $error"
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            else -> {
                Toast.makeText(this, "कोई प्रिंटर नहीं मिला — पहले USB जोड़ें या WiFi प्रिंटर खोजें", Toast.LENGTH_LONG).show()
            }
        }
    }
}
