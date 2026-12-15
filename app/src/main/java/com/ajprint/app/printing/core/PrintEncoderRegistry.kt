package com.ajprint.app.printing.core

/**
 * Registry of implemented encoders. A printer-advertised MIME type is not
 * enough: selection also requires a registered encoder that accepts the
 * capability profile.
 */
class PrintEncoderRegistry {
    private val encoders = linkedMapOf<PrintFormat, PrintEncoder>()

    @Synchronized
    fun register(encoder: PrintEncoder) {
        encoders[encoder.format] = encoder
    }

    @Synchronized
    fun unregister(format: PrintFormat) {
        encoders.remove(format)
    }

    @Synchronized
    fun get(format: PrintFormat): PrintEncoder? = encoders[format]

    @Synchronized
    fun implementedFormats(): Set<PrintFormat> = encoders.keys.toSet()

    @Synchronized
    fun select(
        capabilities: PrinterCapabilityProfile,
        preference: List<PrintFormat>
    ): PrintEncoder? {
        return preference.asSequence()
            .mapNotNull { encoders[it] }
            .firstOrNull { encoder ->
                (if (encoder.format.mimeTypes.isEmpty()) encoder.canEncodeFor(capabilities)
                 else capabilities.advertises(encoder.format)) &&
                    encoder.canEncodeFor(capabilities)
            }
    }

    @Synchronized
    fun availableFor(capabilities: PrinterCapabilityProfile): List<PrintFormat> =
        encoders.values
            .filter { (if (it.format.mimeTypes.isEmpty()) it.canEncodeFor(capabilities) else capabilities.advertises(it.format)) && it.canEncodeFor(capabilities) }
            .map { it.format }
}
