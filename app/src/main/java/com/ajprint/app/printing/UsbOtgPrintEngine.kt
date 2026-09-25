package com.ajprint.app.printing

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log
import com.ajprint.app.utils.EscPosHelper

class UsbOtgPrintEngine(private val context: Context) {

    companion object {
        private const val TAG = "AJ_OTG"
        private const val ACTION_USB_PERMISSION = "com.ajprint.app.USB_PERMISSION"
        private const val CHUNK_SIZE = 4096 // bulkTransfer को छोटे टुकड़ों में भेजना ज़्यादा भरोसेमंद है
    }

    fun findPrinterDevice(): UsbDevice? {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        return usbManager.deviceList.values.find { device ->
            (0 until device.interfaceCount).any { i ->
                device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_PRINTER
            }
        }
    }

    /** पहले परमिशन मांगो, मिलने पर onGranted कॉलबैक में प्रिंट करो */
    fun requestPermissionAndPrint(device: UsbDevice, bitmaps: List<Bitmap>, onDone: (Boolean, String?) -> Unit) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

        if (usbManager.hasPermission(device)) {
            printBitmaps(device, bitmaps, onDone)
            return
        }

        val permissionIntent = PendingIntent.getBroadcast(
            context, 0, Intent(ACTION_USB_PERMISSION),
            PendingIntent.FLAG_MUTABLE
        )
        usbManager.requestPermission(device, permissionIntent)
        // नोट: कॉलिंग Activity को ACTION_USB_PERMISSION broadcast रिसीवर रजिस्टर करना होगा,
        // और ग्रांट मिलने पर printBitmaps(device, bitmaps, onDone) दोबारा कॉल करना होगा।
    }

    fun printBitmaps(device: UsbDevice, bitmaps: List<Bitmap>, onDone: (Boolean, String?) -> Unit) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val usbInterface: UsbInterface = device.getInterface(0)
        val connection: UsbDeviceConnection? = usbManager.openDevice(device)

        if (connection == null) {
            onDone(false, "USB डिवाइस को ओपन नहीं कर पाए")
            return
        }

        val endpoint = (0 until usbInterface.endpointCount)
            .map { usbInterface.getEndpoint(it) }
            .firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }

        if (endpoint == null) {
            onDone(false, "OUT endpoint नहीं मिला")
            connection.close()
            return
        }

        connection.claimInterface(usbInterface, true)

        try {
            val deviceId = getDeviceIdString(connection, usbInterface)
            Log.d(TAG, "Printer Device ID: $deviceId")
            val isThermal = deviceId?.contains("ESC/POS", ignoreCase = true) == true ||
                    deviceId?.contains("POS", ignoreCase = true) == true

            for (bitmap in bitmaps) {
                val data = if (isThermal) {
                    EscPosHelper.initPrinter() + EscPosHelper.bitmapToEscPosRaster(bitmap) + EscPosHelper.cutPaper()
                } else {
                    EscPosHelper.bitmapToPclRaster(bitmap)
                }
                sendInChunks(connection, endpoint, data)
            }
            onDone(true, null)
        } catch (e: Exception) {
            onDone(false, e.message)
        } finally {
            connection.releaseInterface(usbInterface)
            connection.close()
        }
    }

    private fun sendInChunks(connection: UsbDeviceConnection, endpoint: android.hardware.usb.UsbEndpoint, data: ByteArray) {
        var offset = 0
        while (offset < data.size) {
            val length = minOf(CHUNK_SIZE, data.size - offset)
            val chunk = data.copyOfRange(offset, offset + length)
            val sent = connection.bulkTransfer(endpoint, chunk, length, 10000)
            if (sent < 0) throw Exception("USB transfer failed at offset $offset")
            offset += length
        }
    }

    /**
     * USB Printer Class Spec के मुताबिक GET_DEVICE_ID (IEEE 1284) कंट्रोल ट्रांसफर।
     * इससे पता चलता है प्रिंटर PCL, PostScript, या ESC/POS में से क्या सपोर्ट करता है।
     */
    private fun getDeviceIdString(connection: UsbDeviceConnection, usbInterface: UsbInterface): String? {
        val buffer = ByteArray(256)
        val result = connection.controlTransfer(
            0xA1, // Device-to-Host | Class | Interface
            0,    // GET_DEVICE_ID
            0,
            usbInterface.id,
            buffer,
            buffer.size,
            5000
        )
        if (result <= 2) return null
        // पहले 2 बाइट्स स्ट्रिंग की लंबाई (big-endian) होती हैं
        val strLen = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
        val len = minOf(strLen, result - 2, buffer.size - 2)
        return String(buffer, 2, len, Charsets.US_ASCII)
    }
}
