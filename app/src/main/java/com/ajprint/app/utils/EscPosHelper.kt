package com.ajprint.app.utils

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream

/**
 * थर्मल प्रिंटर्स (ESC/POS भाषा) के लिए कमांड्स,
 * साथ ही आम इंकजेट/लेज़र प्रिंटर्स (PCL राक्टर भाषा) के लिए भी।
 */
object EscPosHelper {

    fun initPrinter(): ByteArray = byteArrayOf(0x1B, 0x40)

    fun printText(text: String): ByteArray =
        text.toByteArray(Charsets.UTF_8) + byteArrayOf(0x0A)

    fun cutPaper(): ByteArray = byteArrayOf(0x1D, 0x56, 0x41, 0x10)

    fun openCashDrawer(): ByteArray = byteArrayOf(0x1B, 0x70, 0x00, 0x19, 0xFA.toByte())

    fun alignCenter(): ByteArray = byteArrayOf(0x1B, 0x61, 0x01)

    fun alignLeft(): ByteArray = byteArrayOf(0x1B, 0x61, 0x00)

    /**
     * Bitmap को ESC/POS Raster Bit Image कमांड (GS v 0) में बदलना।
     * ज़्यादातर थर्मल प्रिंटर 1-bit monochrome raster एक्सेप्ट करते हैं,
     * इसलिए हम पहले bitmap को threshold लगाकर black/white कर रहे हैं।
     */
    fun bitmapToEscPosRaster(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val bytesPerRow = (width + 7) / 8
        val out = ByteArrayOutputStream()

        // GS v 0 m xL xH yL yH [data]
        out.write(0x1D); out.write(0x76); out.write(0x30); out.write(0x00)
        out.write(bytesPerRow and 0xFF); out.write((bytesPerRow shr 8) and 0xFF)
        out.write(height and 0xFF); out.write((height shr 8) and 0xFF)

        val rowBytes = ByteArray(bytesPerRow)
        for (y in 0 until height) {
            rowBytes.fill(0)
            for (x in 0 until width) {
                val pixel = bitmap.getPixel(x, y)
                val gray = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                if (gray < 128) { // काला पिक्सेल
                    rowBytes[x / 8] = (rowBytes[x / 8].toInt() or (0x80 shr (x % 8))).toByte()
                }
            }
            out.write(rowBytes)
        }
        return out.toByteArray()
    }

    /**
     * Bitmap को PCL Raster Graphics (HP-कम्पैटिबल इंकजेट/लेज़र) में बदलना।
     * 1-bit monochrome raster, row-by-row, PCL5 कमांड्स के साथ।
     */
    fun bitmapToPclRaster(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val bytesPerRow = (width + 7) / 8
        val out = ByteArrayOutputStream()

        // PCL init + resolution 300dpi + raster mode start
        out.write("\u001B*t300R".toByteArray())      // Resolution 300 dpi
        out.write("\u001B*r0F".toByteArray())         // Raster orientation
        out.write("\u001B*r1A".toByteArray())         // Start raster graphics

        val rowBytes = ByteArray(bytesPerRow)
        for (y in 0 until height) {
            rowBytes.fill(0)
            for (x in 0 until width) {
                val pixel = bitmap.getPixel(x, y)
                val gray = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                if (gray < 128) {
                    rowBytes[x / 8] = (rowBytes[x / 8].toInt() or (0x80 shr (x % 8))).toByte()
                }
            }
            out.write("\u001B*b${bytesPerRow}W".toByteArray()) // Transfer row of N bytes
            out.write(rowBytes)
        }

        out.write("\u001B*rB".toByteArray())  // End raster graphics
        out.write("\u000C".toByteArray())     // Form feed (page eject)
        return out.toByteArray()
    }
}
