package com.ajprint.app.printing.core

/**
 * Wire formats that AJ Print may negotiate with a printer.
 *
 * Listing a format here does NOT mean AJ Print can encode it. An encoder must
 * be registered and the printer must advertise the matching MIME type before
 * the format can be selected for an IPP job.
 */
enum class PrintFormat(
    val displayName: String,
    val mimeTypes: Set<String>
) {
    PDF("PDF", setOf("application/pdf")),
    JPEG("JPEG", setOf("image/jpeg", "image/jpg")),
    PNG("PNG", setOf("image/png")),
    PCL5("PCL 5 Raster", setOf("application/vnd.hp-pcl", "application/pcl")),
    PCL_XL("PCL XL / PCL 6", setOf("application/vnd.hp-pclxl", "application/vnd.hp-pcl-xl")),
    POSTSCRIPT("PostScript", setOf("application/postscript", "application/vnd.cups-postscript")),
    PWG_RASTER("PWG Raster", setOf("image/pwg-raster", "application/vnd.pwg-raster")),
    URF("URF / AirPrint Raster", setOf("image/urf")),
    ESC_POS("ESC/POS", emptySet()),
    ZPL_II("ZPL II", emptySet()),
    EPL("EPL / EPL2", emptySet()),
    TSPL("TSPL / TSPL2", emptySet()),
    CPCL("CPCL", emptySet()),
    ESC_P("Epson ESC/P", emptySet()),
    IBM_PROPRINTER("IBM ProPrinter", emptySet()),
    HPGL2("HP-GL/2", emptySet()),
    XPS("XPS", setOf("application/oxps", "application/vnd.ms-xpsdocument"));

    fun isAdvertisedBy(mimeTypes: Set<String>): Boolean {
        val normalized = mimeTypes.map { normalizeMimeType(it) }.toSet()
        return mimeTypes.isNotEmpty() && this.mimeTypes.any { normalizeMimeType(it) in normalized }
    }

    companion object {
        fun normalizeMimeType(value: String): String =
            value.substringBefore(';').trim().lowercase()

        fun fromMimeType(value: String): PrintFormat? {
            val normalized = normalizeMimeType(value)
            return entries.firstOrNull { format ->
                format.mimeTypes.any { normalizeMimeType(it) == normalized }
            }
        }
    }
}
