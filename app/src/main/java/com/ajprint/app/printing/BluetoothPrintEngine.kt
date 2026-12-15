package com.ajprint.app.printing

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import androidx.core.content.ContextCompat
import com.ajprint.app.utils.EscPosHelper
import java.io.IOException
import java.util.UUID

/**
 * Bluetooth Classic Serial Port Profile transport for paired ESC/POS printers.
 * This intentionally does not claim support for Bluetooth laser/inkjet printers
 * that require a vendor-specific protocol.
 */
class BluetoothPrintEngine(private val context: Context) {
    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val MAX_THERMAL_WIDTH = 576
    }

    fun printBitmaps(device: BluetoothDevice, bitmaps: List<Bitmap>, onDone: (Boolean, String?) -> Unit) {
        Thread {
            var socket: BluetoothSocket? = null
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                ) {
                    throw SecurityException("Bluetooth permission is required")
                }
                socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                socket.connect()
                val output = socket.outputStream
                output.write(EscPosHelper.initPrinter())
                bitmaps.forEach { source ->
                    val bitmap = fitThermalWidth(source)
                    try {
                        output.write(EscPosHelper.bitmapToEscPosRaster(bitmap, maxWidthDots = MAX_THERMAL_WIDTH))
                        output.write(byteArrayOf(0x0A))
                    } finally {
                        if (bitmap !== source && !bitmap.isRecycled) bitmap.recycle()
                    }
                }
                output.flush()
                onDone(true, null)
            } catch (e: Exception) {
                onDone(false, e.message ?: "Bluetooth ESC/POS printing failed")
            } finally {
                try { socket?.close() } catch (_: IOException) {}
            }
        }.apply { name = "AJ-Bluetooth-Print"; isDaemon = true; start() }
    }

    private fun fitThermalWidth(source: Bitmap): Bitmap {
        if (source.width <= MAX_THERMAL_WIDTH) return source
        val targetHeight = (source.height.toDouble() * MAX_THERMAL_WIDTH / source.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, MAX_THERMAL_WIDTH, targetHeight, true)
    }
}
