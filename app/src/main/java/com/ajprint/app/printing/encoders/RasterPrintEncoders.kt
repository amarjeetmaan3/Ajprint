package com.ajprint.app.printing.encoders

import android.graphics.Bitmap
import com.ajprint.app.printing.PrintJobSettings
import com.ajprint.app.printing.core.*
import com.ajprint.app.utils.EscPosHelper
import java.io.OutputStream

/** Page-at-a-time bridge for the current bitmap-based print UI. */
class BitmapListDocumentSource(private val pages: List<Bitmap>) : PrintDocumentSource {
    override val pageCount: Int get() = pages.size
    override val metadata = PrintDocumentMetadata(title = "AJ Print bitmap job")
    override fun renderPage(pageIndex: Int, target: RenderTarget): Bitmap {
        require(pageIndex in pages.indices) { "Page index is out of range" }
        return pages[pageIndex].copy(Bitmap.Config.ARGB_8888, false)
    }
    override fun close() = Unit
}

class EscPosRasterPrintEncoder : PrintEncoder {
    override val format = PrintFormat.ESC_POS
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) = capabilities.supportsLanguage("ESC/POS")
    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer has not identified ESC/POS support")
        require(document.pageCount in 1..1000)
        output.write(EscPosHelper.initPrinter())
        for (index in 0 until document.pageCount) {
            val bitmap = document.renderPage(index, target)
            try {
                output.write(EscPosHelper.bitmapToEscPosRaster(bitmap, settings.thermalWidthDots,
                    settings.rasterThreshold, settings.rasterDithering))
                output.write(byteArrayOf(0x0A))
            } finally { if (!bitmap.isRecycled) bitmap.recycle() }
        }
        output.flush()
    }
}

class Pcl5RasterPrintEncoder : PrintEncoder {
    override val format = PrintFormat.PCL5
    override fun canEncodeFor(capabilities: PrinterCapabilityProfile) = capabilities.advertises(PrintFormat.PCL5)
    override fun encode(document: PrintDocumentSource, capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings, target: RenderTarget, output: OutputStream) {
        if (!canEncodeFor(capabilities)) throw UnsupportedPrintFormatException("Printer does not advertise PCL 5")
        require(target.dpiX == target.dpiY) { "PCL 5 raster currently requires square DPI; requested ${target.dpiX}x${target.dpiY}" }
        require(document.pageCount in 1..1000)
        for (index in 0 until document.pageCount) {
            val bitmap = document.renderPage(index, target)
            try {
                output.write(EscPosHelper.bitmapToPclRaster(bitmap, target.dpiX, 4096,
                    settings.rasterThreshold, settings.rasterDithering))
            } finally { if (!bitmap.isRecycled) bitmap.recycle() }
        }
        output.flush()
    }
}
