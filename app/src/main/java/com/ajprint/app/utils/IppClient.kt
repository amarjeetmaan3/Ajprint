package com.ajprint.app.utils

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.HttpURLConnection
import java.net.URL
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import java.nio.charset.Charset

/**
 * Small IPP/1.1 client for querying advertised printer capabilities.
 * This is a capability probe, not a universal printer driver. Call it off
 * the main thread. Unsupported endpoints return a descriptive failure.
 */
object IppClient {
    data class PrinterCapabilities(
        val printerName: String? = null,
        val makeAndModel: String? = null,
        val documentFormats: Set<String> = emptySet(),
        val mediaSizes: Set<String> = emptySet(),
        val resolutions: Set<String> = emptySet(),
        val colorSupported: Boolean = false,
        val duplexSupported: Boolean = false,
        val printerState: Int? = null,
        val printerStateReasons: Set<String> = emptySet(),
        val compressionFormats: Set<String> = emptySet(),
        val ippVersions: Set<String> = emptySet()
    ) {
        /** PCL 5 is deliberately detected separately from PCL XL/PCL 6. */
        val supportsPcl5: Boolean
            get() = documentFormats.any {
                it.equals("application/vnd.hp-pcl", ignoreCase = true) ||
                    it.equals("application/pcl", ignoreCase = true)
            }

        val supportsPclXl: Boolean
            get() = documentFormats.any {
                it.equals("application/vnd.hp-pclxl", ignoreCase = true) ||
                    it.equals("application/vnd.hp-pcl-xl", ignoreCase = true)
            }

        /** Backwards-compatible alias: this means PCL 5 only, never PCL XL. */
        val supportsPcl: Boolean
            get() = supportsPcl5

        fun toCapabilityProfile() = PrinterCapabilityProfile(
            printerName = printerName,
            makeAndModel = makeAndModel,
            documentFormats = documentFormats,
            mediaSizes = mediaSizes,
            resolutions = resolutions,
            compressionFormats = compressionFormats,
            colorSupported = colorSupported,
            duplexSupported = duplexSupported,
            printerState = printerState,
            printerStateReasons = printerStateReasons
        )

        val supportsPdf: Boolean
            get() = documentFormats.any { it.equals("application/pdf", ignoreCase = true) }

        val supportsPostScript: Boolean
            get() = documentFormats.any {
                it.contains("postscript", ignoreCase = true) ||
                    it.equals("application/vnd.cups-postscript", ignoreCase = true)
            }

        /** Formats advertised by many AirPrint and modern office printers. Detection does not imply encoding support. */
        val supportsPwgRaster: Boolean
            get() = documentFormats.any {
                it.equals("image/pwg-raster", ignoreCase = true) ||
                    it.equals("application/vnd.pwg-raster", ignoreCase = true)
            }

        val supportsUrf: Boolean
            get() = documentFormats.any { it.equals("image/urf", ignoreCase = true) }

        val supportsJpeg: Boolean
            get() = documentFormats.any {
                it.equals("image/jpeg", ignoreCase = true) || it.equals("image/jpg", ignoreCase = true)
            }

        val supportsPng: Boolean
            get() = documentFormats.any { it.equals("image/png", ignoreCase = true) }

        fun summary(): String {
            val features = mutableListOf<String>()
            features += if (colorSupported) "Color" else "Monochrome/unknown"
            if (duplexSupported) features += "Duplex"
            if (supportsPdf) features += "PDF"
            if (supportsPcl5) features += "PCL 5"
            if (supportsPclXl) features += "PCL XL"
            if (supportsPostScript) features += "PostScript"
            if (supportsPwgRaster) features += "PWG Raster"
            if (supportsUrf) features += "URF/AirPrint"
            if (supportsJpeg) features += "JPEG"
            if (supportsPng) features += "PNG"
            return features.joinToString(" · ")
        }
    }

    data class QueryResult(
        val capabilities: PrinterCapabilities? = null,
        val error: String? = null
    )

    private const val TAG_OPERATION_ATTRIBUTES = 0x01
    private const val TAG_END_ATTRIBUTES = 0x03
    private const val TAG_CHARSET = 0x47
    private const val TAG_LANGUAGE = 0x48
    private const val TAG_URI = 0x45
    private const val TAG_KEYWORD = 0x44
    private const val TAG_NAME = 0x42
    private val TEXT_CHARSET: Charset = Charsets.UTF_8

    /** Queries an IPP printer. resource should come from DNS-SD TXT "rp" when present. */
    fun queryPrinterAttributes(
        host: String,
        port: Int = 631,
        resource: String = "/ipp/print",
        secure: Boolean = false,
        timeoutMs: Int = 7000
    ): QueryResult {
        if (host.isBlank() || port !in 1..65535) return QueryResult(error = "Invalid printer address")
        val normalizedResource = "/" + resource.trimStart('/')
        val scheme = if (secure) "https" else "http"
        val ippScheme = if (secure) "ipps" else "ipp"
        val request = buildGetPrinterAttributesRequest("$ippScheme://$host:$port$normalizedResource")
        val connection = try {
            URL("$scheme://$host:$port$normalizedResource").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return QueryResult(error = e.message ?: "Could not open IPP endpoint")
        }

        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/ipp")
            connection.setRequestProperty("Accept", "application/ipp")
            connection.setFixedLengthStreamingMode(request.size)
            connection.outputStream.use { it.write(request) }
            val httpStatus = connection.responseCode
            val response = (if (httpStatus in 200..299) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes() } ?: byteArrayOf()
            if (httpStatus !in 200..299) return QueryResult(error = "IPP endpoint returned HTTP $httpStatus")
            val parsed = parseResponse(stripHttpHeaderIfPresent(response))
            if (parsed.statusCode >= 0x0400) {
                return QueryResult(error = "Printer rejected IPP query (status 0x${parsed.statusCode.toString(16)})")
            }
            QueryResult(capabilities = toCapabilities(parsed.attributes))
        } catch (e: Exception) {
            QueryResult(error = e.message ?: "IPP capability query failed")
        } finally {
            connection.disconnect()
        }
    }

    fun queryPrinterAttributesAsync(
        host: String,
        port: Int = 631,
        resource: String = "/ipp/print",
        secure: Boolean = false,
        onResult: (QueryResult) -> Unit
    ) {
        Thread { onResult(queryPrinterAttributes(host, port, resource, secure)) }
            .apply { name = "AJ-IPP-CapabilityQuery"; isDaemon = true; start() }
    }

    private data class ParsedResponse(val statusCode: Int, val attributes: Map<String, List<String>>)

    private fun buildGetPrinterAttributesRequest(printerUri: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeByte(1); out.writeByte(1) // IPP/1.1
        out.writeShort(0x000B) // Get-Printer-Attributes
        out.writeInt(1) // request-id
        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeAttribute(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeAttribute(out, TAG_LANGUAGE, "attributes-natural-language", "en")
        writeAttribute(out, TAG_URI, "printer-uri", printerUri)
        writeAttribute(out, TAG_NAME, "requesting-user-name", "AJPrint")
        listOf(
            "printer-name",
            "printer-make-and-model",
            "document-format-supported",
            "media-supported",
            "printer-resolution-supported",
            "color-supported",
            "sides-supported",
            "printer-state",
            "printer-state-reasons",
            "compression-supported",
            "ipp-versions-supported"
        ).forEach { writeAttribute(out, TAG_KEYWORD, "requested-attributes", it) }
        out.writeByte(TAG_END_ATTRIBUTES)
        out.flush()
        return bytes.toByteArray()
    }

    private fun writeAttribute(out: DataOutputStream, tag: Int, name: String, value: String) {
        val nameBytes = name.toByteArray(TEXT_CHARSET)
        val valueBytes = value.toByteArray(TEXT_CHARSET)
        out.writeByte(tag)
        out.writeShort(nameBytes.size); out.write(nameBytes)
        out.writeShort(valueBytes.size); out.write(valueBytes)
    }

    private fun stripHttpHeaderIfPresent(response: ByteArray): ByteArray {
        if (response.size < 8) throw EOFException("IPP response was too short")
        for (i in 0 until minOf(response.size - 3, 8192)) {
            if (response[i] == 13.toByte() && response[i + 1] == 10.toByte() &&
                response[i + 2] == 13.toByte() && response[i + 3] == 10.toByte()
            ) {
                val prefix = String(response, 0, i, Charsets.ISO_8859_1)
                if (prefix.startsWith("HTTP/")) return response.copyOfRange(i + 4, response.size)
                break
            }
        }
        return response
    }

    private fun parseResponse(body: ByteArray): ParsedResponse {
        if (body.size < 8) throw EOFException("Invalid IPP response")
        val statusCode = ((body[2].toInt() and 0xff) shl 8) or (body[3].toInt() and 0xff)
        var offset = 8
        var previousName = ""
        val attrs = linkedMapOf<String, MutableList<String>>()
        while (offset < body.size) {
            val tag = body[offset++].toInt() and 0xff
            if (tag == TAG_END_ATTRIBUTES) break
            if (tag < 0x10) continue // IPP group delimiter
            if (offset + 2 > body.size) break
            val nameLength = readUnsignedShort(body, offset); offset += 2
            if (offset + nameLength + 2 > body.size) break
            val name = if (nameLength > 0) {
                String(body, offset, nameLength, TEXT_CHARSET).also { previousName = it }
            } else previousName
            offset += nameLength
            val valueLength = readUnsignedShort(body, offset); offset += 2
            if (offset + valueLength > body.size) break
            val value = decodeValue(tag, body.copyOfRange(offset, offset + valueLength))
            offset += valueLength
            if (name.isNotBlank() && value != null) attrs.getOrPut(name) { mutableListOf() }.add(value)
        }
        return ParsedResponse(statusCode, attrs)
    }

    private fun readUnsignedShort(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)

    private fun decodeValue(tag: Int, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return ""
        if (tag == 0x22 && bytes.size == 1) return if (bytes[0].toInt() == 0) "false" else "true"
        if ((tag == 0x21 || tag == 0x23) && bytes.size == 4) {
            val n = ((bytes[0].toInt() and 0xff) shl 24) or
                ((bytes[1].toInt() and 0xff) shl 16) or
                ((bytes[2].toInt() and 0xff) shl 8) or
                (bytes[3].toInt() and 0xff)
            return n.toString()
        }
        if (tag == 0x32 && bytes.size == 9) {
            val x = readInt(bytes, 0)
            val y = readInt(bytes, 4)
            val units = if (bytes[8].toInt() == 3) "dpi" else "dpcm"
            return "$x x $y $units"
        }
        return String(bytes, TEXT_CHARSET).trim()
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 24) or
            ((bytes[offset + 1].toInt() and 0xff) shl 16) or
            ((bytes[offset + 2].toInt() and 0xff) shl 8) or
            (bytes[offset + 3].toInt() and 0xff)

    private fun values(attrs: Map<String, List<String>>, key: String): List<String> =
        attrs[key].orEmpty().filter { it.isNotBlank() }

    private fun toCapabilities(attrs: Map<String, List<String>>): PrinterCapabilities {
        val color = values(attrs, "color-supported").any { it.equals("true", true) || it == "1" }
        val sides = values(attrs, "sides-supported")
        return PrinterCapabilities(
            printerName = values(attrs, "printer-name").firstOrNull(),
            makeAndModel = values(attrs, "printer-make-and-model").firstOrNull(),
            documentFormats = values(attrs, "document-format-supported").toSet(),
            mediaSizes = values(attrs, "media-supported").toSet(),
            resolutions = values(attrs, "printer-resolution-supported").toSet(),
            colorSupported = color,
            duplexSupported = sides.any {
                it.equals("two-sided-long-edge", true) || it.equals("two-sided-short-edge", true)
            },
            printerState = values(attrs, "printer-state").firstOrNull()?.toIntOrNull(),
            printerStateReasons = values(attrs, "printer-state-reasons").toSet(),
            compressionFormats = values(attrs, "compression-supported").toSet(),
            ippVersions = values(attrs, "ipp-versions-supported").toSet()
        )
    }
}
