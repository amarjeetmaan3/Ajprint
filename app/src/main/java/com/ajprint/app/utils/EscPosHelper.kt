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
        dpi: Int = 300,
        maxWidthDots: Int = 4096,
        threshold: Int = 160,
        dither: Boolean = true
    ): ByteArray = UniversalRasterEncoder.encodePcl5Raster(
        bitmap,
        dpi,
        UniversalRasterEncoder.RasterOptions(maxWidthDots, threshold, dither)
    )
}
