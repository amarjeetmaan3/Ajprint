package com.ajprint.app.service

import android.print.PrinterId
import android.printservice.PrinterDiscoverySession

class AJPrinterDiscoverySession(private val service: AJPrintService) : PrinterDiscoverySession() {
    override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
        // यहाँ हम बाद में USB और WiFi प्रिंटर्स को खोजने का लॉजिक डालेंगे
    }
    override fun onStopPrinterDiscovery() {}
    override fun onValidatePrinters(printerIds: MutableList<PrinterId>) {}
    override fun onStartPrinterStateTracking(printerId: PrinterId) {}
    override fun onStopPrinterStateTracking(printerId: PrinterId) {}
    override fun onDestroy() {}
}

