package com.ajprint.app.service

import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import android.util.Log
import com.ajprint.app.utils.PdfRenderHelper
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine

class AJPrintService : PrintService() {

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        // यह रडार है जो आस-पास के WiFi और OTG प्रिंटर्स को खोजेगा
        return AJPrinterDiscoverySession(this)
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob?) {
        Log.d("AJPrintService", "Print Job Cancelled")
        printJob?.cancel()
    }

    override fun onPrintJobQueued(printJob: PrintJob?) {
        Log.d("AJPrintService", "New Print Job Received!")
        printJob?.let { job ->
            job.start()
            
            // 1. PDF फाइल का डेटा निकालें
            val document = job.document
            val pdfFileDescriptor = document.data
            
            // 2. इसे Bitmap (Raster) में बदलें और प्रिंटर को भेजें
            // यह काम हम बैकग्राउंड थ्रेड में करेंगे ताकि फोन हैंग न हो
            Thread {
                try {
                    val renderer = PdfRenderHelper(this)
                    val bitmaps = renderer.renderPdfToBitmaps(pdfFileDescriptor)
                    
                    // 3. यहाँ चेक करेंगे कि प्रिंटर OTG है या WiFi
                    val printerId = job.info.printerId.localId
                    if (printerId.startsWith("USB")) {
                        UsbOtgPrintEngine(this).printBitmaps(bitmaps)
                    } else {
                        // डमी IP, असली रडार से मिलेगा
                        WifiPrintEngine(this).printBitmaps(bitmaps, "192.168.1.100") 
                    }
                    
                    job.complete()
                } catch (e: Exception) {
                    job.fail("Printing failed: ${e.message}")
                }
            }.start()
        }
    }
}
