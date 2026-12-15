package com.ajprint.app.printing.encoders

import android.graphics.Bitmap
import android.graphics.Color
import com.ajprint.app.printing.PrintJobSettings
import com.ajprint.app.printing.core.PrintDocumentSource
import com.ajprint.app.printing.core.PrintEncoder
import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import java.io.OutputStream
import java.util.Locale

/** ZPL II raster graphics encoder. Requires an explicitly identified ZPL printer. */
class ZplEncoder : PrintEncoder {
    override val format = PrintFormat.ZPL_II
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) =
        capabilities.supportsLanguage("ZPL") || capabilities.supportsLanguage("ZPL II")

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        requireSupported(capabilities)
        require(document.pageCount in 1..1000) { "Document page count is outside the supported range" }
        val maxWidth = settings.thermalWidthDots.coerceIn(8, 12000)
        for (page in 0 until document.pageCount) {
            val bitmap = document.renderPage(page, target)
            try {
                val scaled = scaleToWidth(bitmap, maxWidth)
                try {
                    val rowBytes = (scaled.width + 7) / 8
                    val total = rowBytes.toLong() * scaled.height
                    require(total <= 8_000_000L) { "ZPL page is too large; reduce DPI or paper size" }
                    val header = "^XA^PW${scaled.width}^LL${scaled.height}^FO0,0^GFA,${total},${total},${rowBytes}," 
                    output.write(header.toByteArray(Charsets.US_ASCII))
                    writeHexRaster(scaled, output)
                    output.write("^FS^XZ\n".toByteArray(Charsets.US_ASCII))
                } finally { if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle() }
            } finally { if (!bitmap.isRecycled) bitmap.recycle() }
        }
        output.flush()
    }

    private fun requireSupported(capabilities: PrinterCapabilityProfile) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified ZPL II support")
    }
}

/** EPL/EPL2 monochrome raster encoder using the GW graphic command. */
class EplEncoder : PrintEncoder {
    override val format = PrintFormat.EPL
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) =
        capabilities.supportsLanguage("EPL") || capabilities.supportsLanguage("EPL2")

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified EPL/EPL2 support")
        require(document.pageCount in 1..1000) { "Document page count is outside the supported range" }
        val maxWidth = settings.thermalWidthDots.coerceIn(8, 12000)
        for (page in 0 until document.pageCount) {
            val bitmap = document.renderPage(page, target)
            try {
                val scaled = scaleToWidth(bitmap, maxWidth)
                try {
                    val rowBytes = (scaled.width + 7) / 8
                    require(rowBytes.toLong() * scaled.height <= 8_000_000L) {
                        "EPL page is too large; reduce DPI or paper size"
                    }
                    output.write("N\nq${scaled.width}\nGW0,0,${rowBytes},${scaled.height},".toByteArray(Charsets.US_ASCII))
                    writeBinaryRaster(scaled, output)
                    output.write("\nP1\n".toByteArray(Charsets.US_ASCII))
                } finally { if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle() }
            } finally { if (!bitmap.isRecycled) bitmap.recycle() }
        }
        output.flush()
    }
}

private fun scaleToWidth(source: Bitmap, maxWidth: Int): Bitmap {
    if (source.width <= maxWidth) return source
    val height = (source.height.toDouble() * maxWidth / source.width).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(source, maxWidth, height, true)
}

private fun writeBinaryRaster(bitmap: Bitmap, output: OutputStream) {
    val rowBytes = (bitmap.width + 7) / 8
    val pixels = IntArray(bitmap.width)
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
        val row = ByteArray(rowBytes)
        for (x in 0 until bitmap.width) {
            val c = pixels[x]
            val gray = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
            if (gray < 160) row[x / 8] = (row[x / 8].toInt() or (0x80 ushr (x % 8))).toByte()
        }
        output.write(row)
    }
}

private fun writeHexRaster(bitmap: Bitmap, output: OutputStream) {
    val rowBytes = (bitmap.width + 7) / 8
    val pixels = IntArray(bitmap.width)
    val hex = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
        val row = ByteArray(rowBytes)
        for (x in 0 until bitmap.width) {
            val c = pixels[x]
            val gray = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
            if (gray < 160) row[x / 8] = (row[x / 8].toInt() or (0x80 ushr (x % 8))).toByte()
        }
        for (byte in row) {
            val value = byte.toInt() and 0xFF
            output.write(hex[value ushr 4].toInt())
            output.write(hex[value and 0x0F].toInt())
        }
    }
}

/** PostScript Level 2 grayscale image encoder. Does not claim color PostScript. */
class PostScriptEncoder : PrintEncoder {
    override val format = PrintFormat.POSTSCRIPT
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) = capabilities.advertises(PrintFormat.POSTSCRIPT)

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer does not advertise PostScript")
        require(document.pageCount in 1..1000) { "Document page count is outside the supported range" }
        output.write("%!PS-Adobe-3.0\n%%Creator: AJ Print\n%%Pages: ${document.pageCount}\n%%LanguageLevel: 2\n".toByteArray(Charsets.US_ASCII))
        for (pageIndex in 0 until document.pageCount) {
            val bitmap = document.renderPage(pageIndex, target)
            try {
                val widthPt = bitmap.width * 72.0 / target.dpiX
                val heightPt = bitmap.height * 72.0 / target.dpiY
                output.write("%%Page: ${pageIndex + 1} ${pageIndex + 1}\ngsave\n0 0 translate\n${String.format(Locale.US, "%.3f %.3f scale", widthPt, heightPt)}\n".toByteArray(Charsets.US_ASCII))
                output.write("${bitmap.width} ${bitmap.height} 8 [${bitmap.width} 0 0 -${bitmap.height} 0 ${bitmap.height}] { currentfile ${bitmap.width} string readhexstring pop } image\n".toByteArray(Charsets.US_ASCII))
                val pixels = IntArray(bitmap.width)
                val hex = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)
                for (y in 0 until bitmap.height) {
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
                    for (color in pixels) {
                        val gray = (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000
                        output.write(hex[gray ushr 4].toInt())
                        output.write(hex[gray and 15].toInt())
                    }
                    output.write(10)
                }
                output.write("grestore\nshowpage\n".toByteArray(Charsets.US_ASCII))
            } finally { if (!bitmap.isRecycled) bitmap.recycle() }
        }
        output.write("%%EOF\n".toByteArray(Charsets.US_ASCII))
        output.flush()
    }
}
