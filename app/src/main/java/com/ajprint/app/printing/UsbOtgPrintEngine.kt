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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

class UsbOtgPrintEngine(private val context: Context) {
    companion object {
        private const val TAG = "AJ_OTG"
        private const val ACTION_USB_PERMISSION = "com.ajprint.app.USB_PERMISSION"
        private const val CHUNK_SIZE = 4096
        private const val USB_PRINTER_CLASS = 7
    }

    fun findPrinterDevice(): UsbDevice? {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val devices = usbManager.deviceList.values
        // Prefer the USB Printer Class interface. Keep the bulk-OUT fallback for
        // vendor-specific printers, but do not let it outrank a standards-class printer.
        return devices.firstOrNull { device ->
            (0 until device.interfaceCount).any { device.getInterface(it).interfaceClass == USB_PRINTER_CLASS }
        } ?: devices.firstOrNull { device -> findPrinterInterface(device) != null }
    }

    fun requestPermissionAndPrint(device: UsbDevice, bitmaps: List<Bitmap>, duplexMode: DuplexMode = DuplexMode.ONE_SIDED, onDone: (Boolean, String?) -> Unit) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        if (usbManager.hasPermission(device)) {
            printBitmaps(device, bitmaps, duplexMode, onDone)
            return
        }
        val permissionIntent = PendingIntent.getBroadcast(
            context, device.deviceId,
            Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        usbManager.requestPermission(device, permissionIntent)
    }

    fun printBitmaps(device: UsbDevice, bitmaps: List<Bitmap>, duplexMode: DuplexMode = DuplexMode.ONE_SIDED, onDone: (Boolean, String?) -> Unit) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val usbInterface = findPrinterInterface(device)
        if (usbInterface == null) {
            onDone(false, "इस USB प्रिंटर में समर्थित bulk OUT interface नहीं मिला")
            return
        }
        val connection: UsbDeviceConnection? = usbManager.openDevice(device)
        if (connection == null) {
            onDone(false, "USB डिवाइस को ओपन नहीं कर पाए")
            return
        }
        val endpoint = (0 until usbInterface.endpointCount)
            .map { usbInterface.getEndpoint(it) }
            .firstOrNull {
                it.direction == UsbConstants.USB_DIR_OUT &&
                    it.type == UsbConstants.USB_ENDPOINT_XFER_BULK
            }
        if (endpoint == null) {
            connection.close()
            onDone(false, "Bulk OUT endpoint नहीं मिला")
            return
        }

        try {
            if (!connection.claimInterface(usbInterface, true)) {
                throw IllegalStateException("USB interface claim नहीं हो पाया")
            }
            val deviceId = getDeviceIdString(connection, usbInterface)
            Log.i(TAG, "USB printer identity: " + (deviceId ?: "IEEE-1284 Device ID unavailable"))

            val commands = deviceId?.let { extractCommands(it) }
            val isThermal = deviceId?.contains("ESC/POS", ignoreCase = true) == true ||
                deviceId?.contains("POS", ignoreCase = true) == true
            val advertisesPclm = commands?.any { it.equals("PCLm", true) || it.equals("PCLmS", true) } == true
            val knownM126a = device.productName?.contains("M126a", ignoreCase = true) == true ||
                extractModel(deviceId.orEmpty())?.contains("M126a", ignoreCase = true) == true
            val usePclm = !isThermal && (advertisesPclm || knownM126a)

            if (usePclm) {
                if (duplexMode != DuplexMode.ONE_SIDED) {
                    throw UnsupportedOperationException(
                        "HP M126a के लिए अभी PCLm simplex printing उपलब्ध है। Duplex विकल्प इस printer पर लागू नहीं किया गया।"
                    )
                }
                val pclmFile = File.createTempFile("ajprint-", ".pclm", context.cacheDir)
                try {
                    FileOutputStream(pclmFile).use { output ->
                        PclmBitmapEncoder.write(bitmaps, output)
                    }
                    Log.i(TAG, "Sending PCLm document, pages=" + bitmaps.size + ", bytes=" + pclmFile.length())
                    FileInputStream(pclmFile).use { input ->
                        sendInChunks(connection, endpoint, input)
                    }
                } finally {
                    if (pclmFile.exists() && !pclmFile.delete()) {
                        Log.w(TAG, "Could not remove temporary PCLm file")
                    }
                }
            } else {
                bitmaps.forEachIndexed { index, bitmap ->
                    val data = if (isThermal) {
                        EscPosHelper.initPrinter() + EscPosHelper.bitmapToEscPosRaster(bitmap) + EscPosHelper.cutPaper()
                    } else {
                        EscPosHelper.bitmapToPclRaster(bitmap)
                    }
                    Log.d(TAG, "Sending page " + (index + 1) + "/" + bitmaps.size + ", bytes=" + data.size)
                    sendInChunks(connection, endpoint, data)
                }
            }
            onDone(true, null)
        } catch (e: Exception) {
            Log.e(TAG, "USB print failed", e)
            onDone(false, e.message ?: "USB प्रिंट फेल हुआ")
        } finally {
            try { connection.releaseInterface(usbInterface) } catch (_: Exception) {}
            connection.close()
        }
    }

    private fun findPrinterInterface(device: UsbDevice): UsbInterface? {
        val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
        val withBulkOut = interfaces.filter { usbInterface ->
            (0 until usbInterface.endpointCount).any {
                val endpoint = usbInterface.getEndpoint(it)
                endpoint.direction == UsbConstants.USB_DIR_OUT &&
                    endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK
            }
        }
        return withBulkOut.firstOrNull { it.interfaceClass == USB_PRINTER_CLASS }
            ?: withBulkOut.firstOrNull()
    }

    private fun sendInChunks(connection: UsbDeviceConnection, endpoint: android.hardware.usb.UsbEndpoint, input: InputStream) {
        val buffer = ByteArray(CHUNK_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            var offset = 0
            while (offset < count) {
                val sent = connection.bulkTransfer(endpoint, buffer, offset, count - offset, 10000)
                if (sent <= 0) throw IllegalStateException("USB transfer failed while streaming PCLm at offset " + offset)
                offset += sent
            }
        }
    }

    private fun sendInChunks(connection: UsbDeviceConnection, endpoint: android.hardware.usb.UsbEndpoint, data: ByteArray) {
        var offset = 0
        while (offset < data.size) {
            val length = minOf(CHUNK_SIZE, data.size - offset)
            val chunk = data.copyOfRange(offset, offset + length)
            val sent = connection.bulkTransfer(endpoint, chunk, length, 10000)
            if (sent <= 0) throw IllegalStateException("USB transfer failed at offset $offset")
            offset += sent
        }
    }

    private fun getDeviceIdString(connection: UsbDeviceConnection, usbInterface: UsbInterface): String? {
        val buffer = ByteArray(1024)
        val result = connection.controlTransfer(
            0xA1, 0, 0, usbInterface.id, buffer, buffer.size, 5000
        )
        if (result <= 2) return null
        val declaredLength = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
        if (declaredLength < 2) return null
        // IEEE-1284 length includes the two-byte length field itself.
        val payloadLength = minOf(declaredLength - 2, result - 2, buffer.size - 2)
        if (payloadLength <= 0) return null
        return String(buffer, 2, payloadLength, Charsets.US_ASCII).trim().takeIf { it.isNotEmpty() }
    }

    private fun extractCommands(deviceId: String): List<String> {
        val value = Regex("CMD:([^;]+)", RegexOption.IGNORE_CASE)
            .find(deviceId)?.groupValues?.getOrNull(1) ?: return emptyList()
        return value.split(',', ':').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun extractModel(deviceId: String): String? {
        val manufacturer = Regex("(?:^|;)MFG:([^;]+)", RegexOption.IGNORE_CASE)
            .find(deviceId)?.groupValues?.getOrNull(1)?.trim()
        val model = Regex("(?:^|;)MDL:([^;]+)", RegexOption.IGNORE_CASE)
            .find(deviceId)?.groupValues?.getOrNull(1)?.trim()
        return listOfNotNull(manufacturer, model).joinToString(" ").takeIf { it.isNotBlank() }
    }
}
