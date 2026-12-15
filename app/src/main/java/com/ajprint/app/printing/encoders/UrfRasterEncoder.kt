package com.ajprint.app.printing.encoders

import android.graphics.Bitmap
import android.graphics.Color
import com.ajprint.app.printing.DuplexMode
import com.ajprint.app.printing.PrintJobSettings
import com.ajprint.app.printing.core.PrintColorMode
import com.ajprint.app.printing.core.PrintDocumentSource
import com.ajprint.app.printing.core.PrintEncoder
import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * URF / Apple Raster encoder for the public image/urf IPP format.
 * Header and scanline packet layout cross-checked with the MIT-licensed
 * Adafruit CircuitPython PaperPrint reference implementation.
 *
 * Emits 8-bit W8 grayscale or 24-bit SRGB pages. Each row is independently
 * encoded (no vertical row coalescing), which is valid and keeps memory bounded.
 */
class UrfRasterEncoder : PrintEncoder {
    override val format = PrintFormat.URF
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) =
        capabilities.advertises(PrintFormat.URF)

    override fun encode(
        document: PrintDocumentSource,
        capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings,
        target: RenderTarget,
        output: OutputStream
    ) {
        if (!canEncodeFor(capabilities)) {
            throw UnsupportedPrintFormatException("Printer does not advertise URF / AirPrint Raster")
        }
        require(document.pageCount in 1..1000) { "Document page count is outside the supported range" }
        require(target.dpiX == target.dpiY) { "URF requires one square DPI value" }
        // UNIRAST file header: magic + page count (zero means streaming/unspecified).
        output.write(byteArrayOf(0x55, 0x4E, 0x49, 0x52, 0x41, 0x53, 0x54, 0x00))
        writeInt(output, 0)
        val color = target.colorMode == PrintColorMode.COLOR
        val bytesPerPixel = if (color) 3 else 1
        val duplex = when (settings.duplexMode) {
            DuplexMode.BOTH_SIDES -> 3 // long-edge
            else -> 1
        }
        for (pageIndex in 0 until document.pageCount) {
            val bitmap = document.renderPage(pageIndex, target)
            try {
                require(bitmap.width in 1..12000 && bitmap.height in 1..30000) {
                    "URF page dimensions are outside the safe range"
                }
                require(bitmap.width.toLong() * bitmap.height <= 25_000_000L) {
                    "URF page is too large; reduce DPI or paper size"
                }
                writePageHeader(output, bitmap.width, bitmap.height, target.dpiX, color, duplex)
                val pixels = IntArray(bitmap.width)
                for (y in 0 until bitmap.height) {
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
                    val row = ByteArray(bitmap.width * bytesPerPixel)
                    for (x in pixels.indices) {
                        val pixel = pixels[x]
                        val alpha = Color.alpha(pixel) / 255f
                        val red = (Color.red(pixel) * alpha + 255f * (1f - alpha)).toInt().coerceIn(0, 255)
                        val green = (Color.green(pixel) * alpha + 255f * (1f - alpha)).toInt().coerceIn(0, 255)
                        val blue = (Color.blue(pixel) * alpha + 255f * (1f - alpha)).toInt().coerceIn(0, 255)
                        if (color) {
                            val offset = x * 3
                            row[offset] = red.toByte()
                            row[offset + 1] = green.toByte()
                            row[offset + 2] = blue.toByte()
                        } else {
                            row[x] = ((red * 299 + green * 587 + blue * 114) / 1000).toByte()
                        }
                    }
                    output.write(0) // one encoded scanline
                    encodeRow(row, bytesPerPixel, output)
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
        output.flush()
    }

    private fun writePageHeader(out: OutputStream, width: Int, height: Int, dpi: Int, color: Boolean, duplex: Int) {
        val header = ByteArray(32)
        header[0] = (if (color) 24 else 8).toByte()
        header[1] = (if (color) 1 else 0).toByte()
        header[2] = duplex.toByte()
        // Quality, media type and input slot remain at printer defaults (zero).
        putInt(header, 12, width)
        putInt(header, 16, height)
        putInt(header, 20, dpi)
        out.write(header)
    }

    private fun encodeRow(row: ByteArray, pixelBytes: Int, out: OutputStream) {
        val pixels = row.size / pixelBytes
        fun same(a: Int, b: Int): Boolean {
            val ao = a * pixelBytes
            val bo = b * pixelBytes
            for (channel in 0 until pixelBytes) {
                if (row[ao + channel] != row[bo + channel]) return false
            }
            return true
        }
        var end = pixels
        while (end > 0 && isWhite(row, end - 1, pixelBytes)) end--
        var index = 0
        while (index < end) {
            var run = 1
            while (index + run < end && run < 128 && same(index, index + run)) run++
            if (run >= 2) {
                out.write(run - 1)
                out.write(row, index * pixelBytes, pixelBytes)
                index += run
            } else {
                val start = index
                index++
                while (index < end && index - start < 128) {
                    if (index + 1 < end && same(index, index + 1)) break
                    index++
                }
                val count = index - start
                out.write(if (count == 1) 0 else 257 - count)
                out.write(row, start * pixelBytes, count * pixelBytes)
            }
        }
        if (end < pixels) out.write(0x80) // white-fill the rest of the scanline
    }

    private fun isWhite(row: ByteArray, pixel: Int, pixelBytes: Int): Boolean {
        val offset = pixel * pixelBytes
        for (i in 0 until pixelBytes) if ((row[offset + i].toInt() and 0xff) != 0xff) return false
        return true
    }

    private fun putInt(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value ushr 24).toByte()
        bytes[offset + 1] = (value ushr 16).toByte()
        bytes[offset + 2] = (value ushr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }

    private fun writeInt(out: OutputStream, value: Int) {
        out.write((value ushr 24) and 0xff)
        out.write((value ushr 16) and 0xff)
        out.write((value ushr 8) and 0xff)
        out.write(value and 0xff)
    }
}
