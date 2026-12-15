package com.ajprint.app.printing.core

/**
 * Normalized printer facts collected from an actual protocol query.
 * Unknown values stay unknown; they are not silently treated as supported.
 */
data class PrinterCapabilityProfile(
    val printerName: String? = null,
    val makeAndModel: String? = null,
    val documentFormats: Set<String> = emptySet(),
    val mediaSizes: Set<String> = emptySet(),
    val resolutions: Set<String> = emptySet(),
    val compressionFormats: Set<String> = emptySet(),
    val colorSupported: Boolean? = null,
    val duplexSupported: Boolean? = null,
    val printerState: Int? = null,
    val printerStateReasons: Set<String> = emptySet(),
    /** Explicitly identified printer languages, e.g. TSPL, CPCL, ESC/P. */
    val supportedLanguages: Set<String> = emptySet()
) {
    fun advertises(format: PrintFormat): Boolean = format.isAdvertisedBy(documentFormats)

    fun supportsLanguage(language: String): Boolean =
        supportedLanguages.any { it.trim().equals(language.trim(), ignoreCase = true) }

    fun supportsResolution(dpiX: Int, dpiY: Int): Boolean {
        if (dpiX <= 0 || dpiY <= 0) return false
        return resolutions.any { value ->
            val normalized = value.trim().lowercase()
                .replace(" ", "")
                .replace("dotsperinch", "dpi")
            val match = Regex("""^(\d+)x(\d+)(dpi|dpcm)?$""").matchEntire(normalized)
                ?: return@any false
            val x = match.groupValues[1].toIntOrNull() ?: return@any false
            val y = match.groupValues[2].toIntOrNull() ?: return@any false
            val factor = if (match.groupValues[3] == "dpcm") 2.54 else 1.0
            kotlin.math.round(x * factor).toInt() == dpiX &&
                kotlin.math.round(y * factor).toInt() == dpiY
        }
    }

    fun supportsMedia(media: String): Boolean {
        val requested = media.trim().lowercase().replace("_", "").replace("-", "")
        return mediaSizes.any {
            it.trim().lowercase().replace("_", "").replace("-", "") == requested
        }
    }
}
