package com.ajprint.app.printing.core

/**
 * Safe IPP format negotiation for the encoders AJ Print currently implements.
 * An advertised PCL XL, PostScript, PWG Raster or URF MIME is never treated as
 * PCL 5; those formats require their own encoder before they can be selected.
 */
object IppPrintFormatSelector {
    fun select(
        capabilities: PrinterCapabilityProfile,
        pageCount: Int,
        preferColor: Boolean = capabilities.colorSupported == true
    ): PrintFormat? {
        if (pageCount <= 0) return null
        val preference = buildList {
            // Preserve color when the printer advertises color and accepts PDF.
            if (preferColor && capabilities.colorSupported == true) add(PrintFormat.PDF)
            if (!preferColor) add(PrintFormat.PCL5)
            add(PrintFormat.PWG_RASTER)
            add(PrintFormat.URF)
            if (!preferColor) add(PrintFormat.POSTSCRIPT)
            if (!preferColor || capabilities.colorSupported != true) add(PrintFormat.PDF)
            if (pageCount == 1) {
                add(PrintFormat.JPEG)
                add(PrintFormat.PNG)
            }
        }
        return preference.firstOrNull { capabilities.advertises(it) }
    }
}
