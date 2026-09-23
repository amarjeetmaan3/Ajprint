package com.ajprint.app.service

import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import android.util.Log
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine
import com.ajprint.app.utils.PdfRenderHelper

class AJPrintService : PrintService() {

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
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
            
            val document = job.document
            val pdfFileDescriptor = document.data
            
            Thread {
                try {
                    val renderer = PdfRenderHelper(this)
                    val bitmaps = renderer.renderPdfToBitmaps(pdfFileDescriptor)
                    
                    // Null Safety Fix
                    val printerId = job.info.printerId?.localId ?: ""
                    
                    if (printerId.startsWith("USB")) {
                        UsbOtgPrintEngine(this).printBitmaps(bitmaps)
                    } else {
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
