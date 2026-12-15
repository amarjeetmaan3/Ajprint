package com.ajprint.app.utils

import android.graphics.Bitmap

/**
 * ESC/POS thermal and PCL 5 raster command helpers.
 * Text sent as raw bytes remains legacy/code-page dependent; use
 * unicodeTextToEscPosRaster when the printer's code page is unknown.
 */
object EscPosHelper {
    fun initPrinter(): ByteArray = byteArrayOf(0x1B, 0x40)

    /** Legacy byte-text path; only safe when the printer's active code page is known. */
    fun printText(text: String): ByteArray =
        text.toByteArray(Charsets.UTF_8) + byteArrayOf(0x0A)

    /** Unicode-safe text rendering through Android fonts, then ESC/POS raster. */
    fun unicodeTextToEscPosRaster(
        text: String,
        maxWidthDots: Int = 576,
        textSizePx: Float = 24f
    ): ByteArray {
        val bitmap = UniversalRasterEncoder.unicodeTextToBitmap(text, maxWidthDots, textSizePx)
        return try {
            bitmapToEscPosRaster(bitmap, maxWidthDots)
        } finally {
            bitmap.recycle()
        }
    }

    fun cutPaper(): ByteArray = byteArrayOf(0x1D, 0x56, 0x41, 0x10)
    fun openCashDrawer(): ByteArray = byteArrayOf(0x1B, 0x70, 0x00, 0x19, 0xFA.toByte())
    fun alignCenter(): ByteArray = byteArrayOf(0x1B, 0x61, 0x01)
    fun alignLeft(): ByteArray = byteArrayOf(0x1B, 0x61, 0x00)

    /** GS v 0 monochrome raster with width limiting and optional dithering. */
    fun bitmapToEscPosRaster(
        bitmap: Bitmap,
        maxWidthDots: Int = 576,
        threshold: Int = 160,
        dither: Boolean = true
    ): ByteArray = UniversalRasterEncoder.encodeEscPosRaster(
        bitmap,
        UniversalRasterEncoder.RasterOptions(maxWidthDots, threshold, dither)
    )

    /** PCL 5 monochrome raster with explicit resolution and page dimensions. */
    fun bitmapToPclRaster(
        bitmap: Bitmap,
        dpi: Int = 150,
        maxWidthDots: Int = 4096,
        threshold: Int = 160,
        dither: Boolean = true
    ): ByteArray = UniversalRasterEncoder.encodePcl5Raster(
        bitmap,
        dpi,
        UniversalRasterEncoder.RasterOptions(maxWidthDots, threshold, dither)
    )

    /** Explicit ESC/POS text styling; availability varies by printer firmware. */
    fun textStyle(bold: Boolean = false, doubleWidth: Boolean = false, doubleHeight: Boolean = false): ByteArray {
        val mode = (if (bold) 0x08 else 0) or (if (doubleHeight) 0x10 else 0) or (if (doubleWidth) 0x20 else 0)
        return byteArrayOf(0x1B, 0x21, mode.toByte())
    }

    /** Select a printer-specific ESC/POS code-table index; caller must know the supported table. */
    fun selectCharacterCodeTable(table: Int): ByteArray {
        require(table in 0..255) { "ESC/POS character table index must be 0..255" }
        return byteArrayOf(0x1B, 0x74, table.toByte())
    }

    /** Print Code 128 data. Uses subset B; input must be printable ASCII. */
    fun code128Barcode(data: String, height: Int = 80, moduleWidth: Int = 2): ByteArray {
        require(data.isNotEmpty() && data.length <= 250) { "Code 128 data length must be 1..250 characters" }
        require(data.all { it.code in 32..126 }) { "Code 128 subset B accepts printable ASCII only" }
        require(height in 1..255) { "Barcode height must be 1..255 dots" }
        require(moduleWidth in 2..6) { "Barcode module width must be 2..6" }
        val payload = ("{B" + data).toByteArray(Charsets.US_ASCII)
        return byteArrayOf(0x1D, 0x68, height.toByte(), 0x1D, 0x77, moduleWidth.toByte(),
            0x1D, 0x48, 0x02, 0x1D, 0x6B, 0x49, payload.size.toByte()) + payload
    }

    /** ESC/POS QR Code Model 2. Error correction: 48=L, 49=M, 50=Q, 51=H. */
    fun qrCode(data: String, moduleSize: Int = 6, errorCorrection: Int = 49): ByteArray {
        require(data.isNotEmpty()) { "QR data cannot be empty" }
        require(moduleSize in 1..16) { "QR module size must be 1..16" }
        require(errorCorrection in 48..51) { "QR error correction must be 48..51" }
        val payload = data.toByteArray(Charsets.UTF_8)
        require(payload.size <= 7000) { "QR payload is too large for the supported ESC/POS command" }
        fun command(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }
        val storeLength = payload.size + 3
        return command(0x1D,0x28,0x6B,0x04,0x00,0x31,0x41,0x32,0x00) +
            command(0x1D,0x28,0x6B,0x03,0x00,0x31,0x43,moduleSize) +
            command(0x1D,0x28,0x6B,0x03,0x00,0x31,0x45,errorCorrection) +
            command(0x1D,0x28,0x6B,storeLength and 0xFF,(storeLength ushr 8) and 0xFF,0x31,0x50,0x30) +
            payload +
            command(0x1D,0x28,0x6B,0x03,0x00,0x31,0x51,0x30)
    }
}
