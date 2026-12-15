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
import com.ajprint.app.printing.core.PrintColorMode
import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import com.ajprint.app.printing.core.PrinterLanguageDetector
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.encoders.BitmapListDocumentSource
import com.ajprint.app.printing.encoders.DefaultEncoderRegistry
import java.io.ByteArrayOutputStream

class UsbOtgPrintEngine(private val context: Context) {
    companion object {
        private const val TAG = "AJ_OTG"
        private const val ACTION_USB_PERMISSION = "com.ajprint.app.USB_PERMISSION"
        private const val CHUNK_SIZE = 4096
    }

    fun findPrinterDevice(): UsbDevice? {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        return usbManager.deviceList.values.find { device -> findPrinterInterface(device) != null }
    }

    fun requestPermissionAndPrint(device: UsbDevice, bitmaps: List<Bitmap>, settings: PrintJobSettings = PrintJobSettings(), onDone: (Boolean, String?) -> Unit) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        if (usbManager.hasPermission(device)) {
            printBitmaps(device, bitmaps, settings, onDone)
            return
        }
        val permissionIntent = PendingIntent.getBroadcast(
            context, device.deviceId,
            Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        usbManager.requestPermission(device, permissionIntent)
    }

    fun printBitmaps(device: UsbDevice, bitmaps: List<Bitmap>, settings: PrintJobSettings = PrintJobSettings(), onDone: (Boolean, String?) -> Unit) {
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
            Log.d(TAG, "Printer Device ID: $deviceId")
            val commandField = deviceId.orEmpty()
            val upperId = commandField.uppercase()
            val commandSet = when {
                upperId.contains("CMD:") -> upperId.substringAfter("CMD:").substringBefore(';')
                upperId.contains("COMMAND SET:") -> upperId.substringAfter("COMMAND SET:").substringBefore(';')
                else -> ""
            }
            val isThermal = commandSet.contains("ESC/POS") || commandSet.contains("POS")
            val advertisesPclXl = commandSet.contains("PCLXL") || commandSet.contains("PCL XL")
            if (advertisesPclXl && !PrinterLanguageDetector.supportsPcl5(commandSet)) {
                throw IllegalStateException("यह USB प्रिंटर केवल PCL XL बताता है; AJ Print में अभी PCL XL encoder उपलब्ध नहीं है")
            }
            if (isThermal) {
                bitmaps.forEach { bitmap ->
                    val data = EscPosHelper.initPrinter() +
                        EscPosHelper.bitmapToEscPosRaster(bitmap, maxWidthDots = settings.thermalWidthDots, threshold = settings.rasterThreshold, dither = settings.rasterDithering) +
                        byteArrayOf(0x0A) + EscPosHelper.cutPaper()
                    sendInChunks(connection, endpoint, data)
                }
            } else {
                val languages = buildSet {
                    if (commandSet.contains("ZPL")) add("ZPL II")
                    if (commandSet.contains("EPL")) add("EPL2")
                    if (commandSet.contains("TSPL")) add("TSPL2")
                    if (commandSet.contains("CPCL")) add("CPCL")
                    if (commandSet.contains("ESC/P") && !commandSet.contains("ESC/POS")) add("ESC/P")
                    if (commandSet.contains("PROPRINTER") || commandSet.contains("PPDS")) add("IBM ProPrinter")
                    if (commandSet.contains("HP-GL/2") || commandSet.contains("HPGL/2")) add("HP-GL/2")
                }
                val documentFormats = if (PrinterLanguageDetector.supportsPcl5(commandSet)) setOf("application/vnd.hp-pcl") else emptySet()
                val profile = PrinterCapabilityProfile(
                    makeAndModel = deviceId,
                    documentFormats = documentFormats,
                    supportedLanguages = languages
                )
                val preference = listOf(
                    PrintFormat.ZPL_II, PrintFormat.EPL, PrintFormat.TSPL, PrintFormat.CPCL,
                    PrintFormat.ESC_P, PrintFormat.IBM_PROPRINTER, PrintFormat.HPGL2, PrintFormat.PCL5
                )
                val registry = DefaultEncoderRegistry.create()
                val encoder = registry.select(profile, preference)
                    ?: throw IllegalStateException("USB प्रिंटर का समर्थित command language पहचान नहीं पाया; सुरक्षित रूप से print रोक दिया गया")
                val source = BitmapListDocumentSource(bitmaps)
                try {
                    val payload = ByteArrayOutputStream()
                    encoder.encode(
                        source, profile, settings,
                        RenderTarget(settings.targetDpi, settings.targetDpi, PrintColorMode.GRAYSCALE),
                        payload
                    )
                    sendInChunks(connection, endpoint, payload.toByteArray())
                } finally {
                    source.close()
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
        return interfaces.firstOrNull { usbInterface ->
            (usbInterface.interfaceClass == UsbConstants.USB_CLASS_PRINTER ||
                (0 until usbInterface.endpointCount).any { usbInterface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK }) &&
                (0 until usbInterface.endpointCount).any {
                    val endpoint = usbInterface.getEndpoint(it)
                    endpoint.direction == UsbConstants.USB_DIR_OUT &&
                        endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK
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
        val buffer = ByteArray(256)
        val result = connection.controlTransfer(
            0xA1, 0, 0, usbInterface.id, buffer, buffer.size, 5000
        )
        if (result <= 2) return null
        val strLen = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
        val len = minOf(strLen, result - 2, buffer.size - 2)
        return String(buffer, 2, len, Charsets.US_ASCII)
    }
}