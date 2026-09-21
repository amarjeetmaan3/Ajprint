package com.ajprint.app.printing

import android.content.Context
import android.graphics.Bitmap
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.util.Log

class UsbOtgPrintEngine(private val context: Context) {

    fun printBitmaps(bitmaps: List<Bitmap>) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val deviceList = usbManager.deviceList
        
        // क्लास 7 (Printer) वाला डिवाइस खोजना
        val printerDevice = deviceList.values.find { device ->
            (0 until device.interfaceCount).any { i ->
                device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_PRINTER
            }
        }

        if (printerDevice == null) {
            Log.e("AJ_OTG", "No OTG Printer Found!")
            return
        }

        val connection = usbManager.openDevice(printerDevice)
        val usbInterface = printerDevice.getInterface(0)
        
        // Bulk Endpoint खोजना (जहाँ से डेटा जाएगा)
        val endpoint = (0 until usbInterface.endpointCount)
            .map { usbInterface.getEndpoint(it) }
            .firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }

        if (connection != null && endpoint != null) {
            connection.claimInterface(usbInterface, true)

            for (bitmap in bitmaps) {
                // यहाँ Bitmap को PCLm या ESC/POS (Raw Bytes) में बदला जाएगा
                val rawData = convertBitmapToPrinterLanguage(bitmap) 
                
                // डेटा को प्रिंटर के अंदर धकेलना
                connection.bulkTransfer(endpoint, rawData, rawData.size, 10000)
            }

            connection.releaseInterface(usbInterface)
            connection.close()
        }
    }

    private fun convertBitmapToPrinterLanguage(bitmap: Bitmap): ByteArray {
        // HP 126A के लिए Raster to PCL बाइट कन्वर्ज़न लॉजिक
        // यह हिस्सा थर्मल (ESC/POS) और लेज़र के लिए अलग-अलग होगा
        // फिलहाल यह एक डमी ESC/PCL इनिशियलाइज़ेशन कमांड है
        return byteArrayOf(0x1B, 0x45) 
    }
}
