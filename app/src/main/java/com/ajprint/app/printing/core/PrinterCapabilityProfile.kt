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
    val printerStateReasons: Set<String> = emptySet()
) {
    fun advertises(format: PrintFormat): Boolean =
        format.isAdvertisedBy(documentFormats)

    fun supportsResolution(dpiX: Int, dpiY: Int): Boolean =
        resolutions.any { value ->
            val normalized = value.lowercase().replace(" ", "")
            normalized.startsWith("${dpiX}x${dpiY}") ||
                (dpiX == dpiY && normalized.startsWith("${dpiX}x${dpiY}"))
        }

    fun supportsMedia(media: String): Boolean =
        mediaSizes.any { it.equals(media, ignoreCase = true) }
}
