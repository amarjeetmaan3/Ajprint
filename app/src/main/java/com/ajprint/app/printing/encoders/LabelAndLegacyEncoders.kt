package com.ajprint.app.printing.encoders

import android.graphics.Bitmap
import com.ajprint.app.printing.PrintJobSettings
import com.ajprint.app.printing.core.PrintDocumentSource
import com.ajprint.app.printing.core.PrintEncoder
import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.ceil

/**
 * Real command-stream encoders for label and legacy dot-matrix/vector languages.
 * Printer language support must be explicitly identified before these encoders
 * are selected; a generic "raw" network port is not proof of language support.
 */
abstract class RasterCommandEncoder : PrintEncoder {
    protected fun requirePages(document: PrintDocumentSource) {
        if (document.pageCount !in 1..1000) {
            throw UnsupportedPrintFormatException("Document page count is outside the supported range")
        }
    }

    protected fun withPageBitmaps(
        document: PrintDocumentSource,
        target: RenderTarget,
        output: OutputStream,
        writer: (Bitmap, OutputStream) -> Unit
    ) {
        requirePages(document)
        for (index in 0 until document.pageCount) {
            val bitmap = document.renderPage(index, target)
            try {
                writer(bitmap, output)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
        output.flush()
    }

    protected fun monoRows(bitmap: Bitmap, maxWidth: Int): Pair<Int, List<ByteArray>> {
        val width = minOf(bitmap.width, maxWidth).coerceAtLeast(1)
        val height = (bitmap.height.toDouble() * width / bitmap.width).toInt().coerceAtLeast(1)
        val scaled = if (width == bitmap.width && height == bitmap.height) bitmap
            else Bitmap.createScaledBitmap(bitmap, width, height, true)
        try {
            val bytesPerRow = (width + 7) / 8
            val rows = ArrayList<ByteArray>(height)
            val pixels = IntArray(width)
            for (y in 0 until height) {
                scaled.getPixels(pixels, 0, width, 0, y, width, 1)
                val row = ByteArray(bytesPerRow)
                for (x in 0 until width) {
                    val c = pixels[x]
                    val gray = (android.graphics.Color.red(c) * 299 +
                        android.graphics.Color.green(c) * 587 +
                        android.graphics.Color.blue(c) * 114) / 1000
                    if (gray < 160) row[x / 8] = (row[x / 8].toInt() or (0x80 ushr (x % 8))).toByte()
                }
                rows.add(row)
            }
            return width to rows
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }
    }
}

class TsplEncoder : RasterCommandEncoder() {
    override val format = PrintFormat.TSPL
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) =
        capabilities.supportsLanguage("TSPL") || capabilities.supportsLanguage("TSPL2")

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified TSPL/TSPL2 support")
        val widthMm = when (settings.paperSize.uppercase()) { "58MM", "58 MM" -> 48; "80MM", "80 MM" -> 72; else -> 100 }
        val heightMm = 150
        withPageBitmaps(document, target, output) { bitmap, out ->
            val (width, rows) = monoRows(bitmap, widthMm * target.dpiX / 25)
            out.write("SIZE ${widthMm} mm,${heightMm} mm\r\nGAP 2 mm,0 mm\r\nDIRECTION 1\r\nCLS\r\n".toByteArray(Charsets.US_ASCII))
            out.write("BITMAP 0,0,${(width + 7) / 8},${rows.size},0,".toByteArray(Charsets.US_ASCII))
            rows.forEach(out::write)
            out.write("\r\nPRINT 1,1\r\n".toByteArray(Charsets.US_ASCII))
        }
    }
}

class CpclEncoder : RasterCommandEncoder() {
    override val format = PrintFormat.CPCL
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) = capabilities.supportsLanguage("CPCL")

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified CPCL support")
        withPageBitmaps(document, target, output) { bitmap, out ->
            val (width, rows) = monoRows(bitmap, 576)
            val bytesPerRow = (width + 7) / 8
            val height = rows.size
            out.write("! 0 200 200 $height 1\r\nPAGE-WIDTH $width\r\nEG $bytesPerRow $height 0 0 ".toByteArray(Charsets.US_ASCII))
            rows.forEach(out::write)
            out.write("\r\nFORM\r\nPRINT\r\n".toByteArray(Charsets.US_ASCII))
        }
    }
}

class EpsonEscPEncoder : RasterCommandEncoder() {
    override val format = PrintFormat.ESC_P
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) = capabilities.supportsLanguage("ESC/P")

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified Epson ESC/P support")
        withPageBitmaps(document, target, output) { bitmap, out ->
            val (width, rows) = monoRows(bitmap, 2040)
            out.write(byteArrayOf(0x1B, 0x40))
            var y = 0
            while (y < rows.size) {
                val count = minOf(8, rows.size - y)
                out.write(byteArrayOf(0x1B, 0x2A, 0, (width and 0xFF).toByte(), ((width ushr 8) and 0xFF).toByte()))
                for (x in 0 until width) {
                    for (bit in 0 until 8) {
                        val row = if (bit < count) rows[y + bit] else null
                        val value = if (row != null && (row[x / 8].toInt() and (0x80 ushr (x % 8))) != 0) 1 else 0
                        out.write(value)
                    }
                }
                out.write(byteArrayOf(0x0D, 0x0A))
                y += count
            }
            out.write(byteArrayOf(0x0C))
        }
    }
}

class IbmProPrinterEncoder : RasterCommandEncoder() {
    override val format = PrintFormat.IBM_PROPRINTER
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) =
        capabilities.supportsLanguage("IBM ProPrinter") || capabilities.supportsLanguage("PPDS")

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified IBM ProPrinter/PPDS support")
        withPageBitmaps(document, target, output) { bitmap, out ->
            val (width, rows) = monoRows(bitmap, 960)
            out.write(byteArrayOf(0x1B, 0x40))
            var y = 0
            while (y < rows.size) {
                val count = minOf(8, rows.size - y)
                val data = ByteArrayOutputStream()
                for (x in 0 until width) {
                    var column = 0
                    for (bit in 0 until 8) {
                        if (bit < count && (rows[y + bit][x / 8].toInt() and (0x80 ushr (x % 8))) != 0) {
                            column = column or (1 shl (7 - bit))
                        }
                    }
                    data.write(column)
                }
                val payload = data.toByteArray()
                out.write(byteArrayOf(0x1B, 0x4B, (payload.size and 0xFF).toByte(), ((payload.size ushr 8) and 0xFF).toByte()))
                out.write(payload)
                out.write(byteArrayOf(0x0D, 0x0A))
                y += count
            }
            out.write(byteArrayOf(0x0C))
        }
    }
}

class HpGl2Encoder : RasterCommandEncoder() {
    override val format = PrintFormat.HPGL2
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) = capabilities.supportsLanguage("HP-GL/2")

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified HP-GL/2 support")
        withPageBitmaps(document, target, output) { bitmap, out ->
            val (width, rows) = monoRows(bitmap, 4096)
            out.write("IN;SP1;PA;".toByteArray(Charsets.US_ASCII))
            // Each contiguous black run becomes a filled vector rectangle.
            rows.forEachIndexed { y, row ->
                var x = 0
                while (x < width) {
                    while (x < width && (row[x / 8].toInt() and (0x80 ushr (x % 8))) == 0) x++
                    val start = x
                    while (x < width && (row[x / 8].toInt() and (0x80 ushr (x % 8))) != 0) x++
                    if (x > start) {
                        val x0 = start * 40
                        val x1 = x * 40
                        val y0 = (rows.size - y) * 40
                        out.write("PU$x0,$y0;PM0;PD$x1,$y0,$x1,${y0 - 40},$x0,${y0 - 40},$x0,$y0;PM2;FP;".toByteArray(Charsets.US_ASCII))
                    }
                }
            }
            out.write("SP0;PG;".toByteArray(Charsets.US_ASCII))
        }
    }
}

/** Native XPS pass-through is permitted only when the printer advertises XPS. */
class XpsPassthroughEncoder : PrintEncoder {
    override val format = PrintFormat.XPS
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) =
        capabilities.advertises(PrintFormat.XPS)

    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer does not advertise XPS")
        if (document.metadata.sourceMimeType?.contains("xps", ignoreCase = true) != true) {
            throw UnsupportedPrintFormatException("XPS pass-through requires an original XPS document")
        }
        val input = document.openOriginalDocumentStream()
            ?: throw UnsupportedPrintFormatException("Original XPS bytes are unavailable; no lossy conversion will be attempted")
        input.use { it.copyTo(output) }
        output.flush()
    }
}
