package com.ajprint.app.printing.core

/** Capability-aware IPP format selection. */
object IppPrintFormatSelector {
    private val encoderBackedFormats = setOf(PrintFormat.PCL5, PrintFormat.PWG_RASTER, PrintFormat.URF, PrintFormat.POSTSCRIPT)

    fun select(
        capabilities: PrinterCapabilityProfile,
        pageCount: Int,
        preferColor: Boolean = capabilities.colorSupported == true,
        registry: PrintEncoderRegistry? = null
    ): PrintFormat? {
        if (pageCount <= 0) return null
        val preference = buildList {
            if (preferColor && capabilities.colorSupported == true) add(PrintFormat.PDF)
            if (!preferColor) add(PrintFormat.PCL5)
            add(PrintFormat.PWG_RASTER)
            add(PrintFormat.URF)
            if (!preferColor) add(PrintFormat.POSTSCRIPT)
            if (!preferColor || capabilities.colorSupported != true) add(PrintFormat.PDF)
            if (pageCount == 1) { add(PrintFormat.JPEG); add(PrintFormat.PNG) }
        }
        return preference.firstOrNull { format ->
            capabilities.advertises(format) &&
                (registry == null || format !in encoderBackedFormats || registry.get(format)?.canEncodeFor(capabilities) == true)
        }
    }
}
