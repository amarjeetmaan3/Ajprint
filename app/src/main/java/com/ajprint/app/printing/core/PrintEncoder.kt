package com.ajprint.app.printing.core

import android.graphics.Bitmap
import com.ajprint.app.printing.PrintJobSettings
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/** A page source that can render one page at a time to avoid retaining every page bitmap. */
interface PrintDocumentSource : Closeable {
    val pageCount: Int
    val metadata: PrintDocumentMetadata

    /** The caller owns and must recycle the returned bitmap. */
    fun renderPage(pageIndex: Int, target: RenderTarget): Bitmap

    /** Original bytes are available only for safe native-format pass-through. */
    fun openOriginalDocumentStream(): InputStream? = null
}

data class PrintDocumentMetadata(
    val title: String? = null,
    val sourceMimeType: String? = null,
    val pageWidthPoints: Float? = null,
    val pageHeightPoints: Float? = null
)

data class RenderTarget(
    val dpiX: Int = 300,
    val dpiY: Int = 300,
    val colorMode: PrintColorMode = PrintColorMode.COLOR
) {
    init {
        require(dpiX in 72..2400) { "Horizontal resolution must be between 72 and 2400 DPI" }
        require(dpiY in 72..2400) { "Vertical resolution must be between 72 and 2400 DPI" }
    }
}

enum class PrintColorMode { MONOCHROME, GRAYSCALE, COLOR }

/**
 * A real wire-format encoder. Implementations must emit only the format named
 * by [format] and must not infer support from a printer's marketing name.
 */
interface PrintEncoder {
    val format: PrintFormat
    fun canEncodeFor(capabilities: PrinterCapabilityProfile): Boolean

    /** Writes a complete print stream. The transport owns and closes [output]. */
    fun encode(
        document: PrintDocumentSource,
        capabilities: PrinterCapabilityProfile,
        settings: PrintJobSettings,
        target: RenderTarget,
        output: OutputStream
    )
}

class UnsupportedPrintFormatException(message: String) : IllegalStateException(message)
