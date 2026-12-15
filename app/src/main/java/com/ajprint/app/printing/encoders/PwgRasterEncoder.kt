package com.ajprint.app.printing.encoders

import android.graphics.Bitmap
import android.graphics.Color
import com.ajprint.app.printing.PrintJobSettings
import com.ajprint.app.printing.DuplexMode
import com.ajprint.app.printing.Orientation
import com.ajprint.app.printing.core.PrintDocumentSource
import com.ajprint.app.printing.core.PrintEncoder
import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import com.ajprint.app.printing.core.PrintColorMode
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * PWG 5102.4 raster subset: RaS2, 1796-byte page headers, 8-bit sGray/sRGB
 * and PackBits-like scanline compression. Pages are encoded one at a time.
 */
class PwgRasterEncoder : PrintEncoder {
    override val format = PrintFormat.PWG_RASTER
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) =
        capabilities.advertises(PrintFormat.PWG_RASTER)

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer does not advertise PWG Raster")
        require(document.pageCount in 1..1000) { "Document page count is outside the supported range" }
        output.write(SYNC)
        for (pageIndex in 0 until document.pageCount) {
            val bitmap = document.renderPage(pageIndex, target)
            try { encodePage(bitmap, target, settings, document.pageCount, output) }
            finally { if (!bitmap.isRecycled) bitmap.recycle() }
        }
        output.flush()
    }

    private fun encodePage(bitmap: Bitmap, target: RenderTarget, settings: PrintJobSettings, pageCount: Int, out: OutputStream) {
        require(bitmap.width in 1..12000 && bitmap.height in 1..30000) { "PWG page dimensions are outside the safe range" }
        require(bitmap.width.toLong() * bitmap.height <= 25_000_000L) { "PWG page is too large; reduce DPI or paper size" }
        val color = target.colorMode == PrintColorMode.COLOR
        val components = if (color) 3 else 1
        val header = ByteArray(1796)
        putCString(header, 0, "PwgRaster")
        putInt(header, 272, if (settings.duplexMode == DuplexMode.ONE_SIDED) 0 else 1)
        putInt(header, 276, target.dpiX); putInt(header, 280, target.dpiY)
        putInt(header, 340, settings.copies.coerceIn(1, 999))
        putInt(header, 344, if (settings.orientation == Orientation.LANDSCAPE) 1 else 0)
        putInt(header, 352, (bitmap.width * 72.0 / target.dpiX).roundToInt())
        putInt(header, 356, (bitmap.height * 72.0 / target.dpiY).roundToInt())
        putInt(header, 372, bitmap.width); putInt(header, 376, bitmap.height)
        putInt(header, 384, 8); putInt(header, 388, components * 8)
        putInt(header, 392, bitmap.width * components)
        putInt(header, 396, 0) // chunky pixel order
        putInt(header, 400, if (color) 19 else 18) // sRGB / sGray
        putInt(header, 420, components); putInt(header, 452, pageCount)
        putInt(header, 456, 1); putInt(header, 460, 1)
        putInt(header, 480, 0x00FFFFFF)
        out.write(header)

        val pixels = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            val row = ByteArray(bitmap.width * components)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (x in pixels.indices) {
                val c = pixels[x]
                val a = Color.alpha(c) / 255f
                val r = (Color.red(c) * a + 255f * (1f - a)).roundToInt().coerceIn(0, 255)
                val g = (Color.green(c) * a + 255f * (1f - a)).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(c) * a + 255f * (1f - a)).roundToInt().coerceIn(0, 255)
                if (color) {
                    row[x * 3] = r.toByte(); row[x * 3 + 1] = g.toByte(); row[x * 3 + 2] = b.toByte()
                } else row[x] = ((r * 299 + g * 587 + b * 114) / 1000).toByte()
            }
            out.write(0) // one scanline in this row run
            out.write(packBits(row, components))
        }
    }

    private fun packBits(row: ByteArray, pixelBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val count = row.size / pixelBytes
        var i = 0
        fun same(a: Int, b: Int): Boolean {
            for (c in 0 until pixelBytes) if (row[a * pixelBytes + c] != row[b * pixelBytes + c]) return false
            return true
        }
        while (i < count) {
            var run = 1
            while (i + run < count && run < 128 && same(i, i + run)) run++
            if (run >= 2) {
                out.write(run - 1); out.write(row, i * pixelBytes, pixelBytes); i += run
            } else {
                val start = i++
                while (i < count && i - start < 128) {
                    if (i + 1 < count && same(i, i + 1)) break
                    i++
                }
                val literalCount = i - start
                out.write(257 - literalCount)
                out.write(row, start * pixelBytes, literalCount * pixelBytes)
            }
        }
        return out.toByteArray()
    }

    private fun putCString(bytes: ByteArray, offset: Int, value: String) {
        val data = value.toByteArray(Charsets.US_ASCII)
        data.copyInto(bytes, offset, 0, minOf(data.size, 63))
    }
    private fun putInt(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value ushr 24).toByte()
        bytes[offset + 1] = (value ushr 16).toByte()
        bytes[offset + 2] = (value ushr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }
    companion object { private val SYNC = byteArrayOf(0x52, 0x61, 0x53, 0x32) }
}
