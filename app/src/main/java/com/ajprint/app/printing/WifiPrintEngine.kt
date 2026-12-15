package com.ajprint.app.printing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.ajprint.app.utils.EscPosHelper
import com.ajprint.app.utils.IppClient
import com.ajprint.app.utils.UniversalRasterEncoder
import com.ajprint.app.printing.core.IppPrintFormatSelector
import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrintEncoderRegistry
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.PrintColorMode
import com.ajprint.app.printing.encoders.DefaultEncoderRegistry
import com.ajprint.app.printing.encoders.BitmapListDocumentSource
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

private val ajPrintEncoderRegistry by lazy { DefaultEncoderRegistry.create() }

enum class PrinterTransport { RAW_PDL, IPP, IPPS, LPD }

data class DiscoveredPrinter(
    val name: String,
    val host: String,
    val port: Int,
    val transport: PrinterTransport = if (port == 631) PrinterTransport.IPP else PrinterTransport.RAW_PDL,
    val capabilities: IppClient.PrinterCapabilities? = null,
    val resource: String = "/ipp/print",
    val pdlLanguage: String? = null
) {
    fun displayName(): String {
        val model = capabilities?.makeAndModel?.takeIf { it.isNotBlank() }
        val resolvedName = capabilities?.printerName?.takeIf { it.isNotBlank() } ?: name
        val identity = model?.let { "$resolvedName — $it" } ?: resolvedName
        val featureText = capabilities?.summary()
        val transportLabel = when (transport) {
            PrinterTransport.IPP -> "IPP"
            PrinterTransport.IPPS -> "IPPS"
            PrinterTransport.LPD -> "LPD"
            PrinterTransport.RAW_PDL -> "RAW"
        }
        return if (featureText.isNullOrBlank()) {
            "$identity ($transportLabel · $host:$port)"
        } else {
            "$identity ($transportLabel · $host:$port) · $featureText"
        }
    }
}

class WifiPrintEngine(private val context: Context) {
    companion object {
        private const val TAG = "AJ_WIFI"
        private const val RAW_PORT = 9100
        private const val IPP_PORT = 631
        private const val LPD_PORT = 515
    }

    private val nsdManager by lazy { context.getSystemService(Context.NSD_SERVICE) as NsdManager }
    private val discoveryListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val discoveredKeys = mutableSetOf<String>()

    /** Discover JetDirect/RAW, IPP (AirPrint/Mopria-style), and LPD DNS-SD services. */
    @Synchronized
    fun discoverPrinters(onFound: (DiscoveredPrinter) -> Unit, onError: (String) -> Unit) {
        stopDiscovery()
        discoveredKeys.clear()
        listOf("_pdl-datastream._tcp.", "_ipp._tcp.", "_ipps._tcp.", "_printer._tcp.").forEach { serviceType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            Log.w(TAG, "Resolve failed for ${info.serviceName}: $errorCode")
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            val port = info.port.takeIf { it in 1..65535 } ?: return
                            val type = info.serviceType.orEmpty()
                            val transport = when {
                                type.contains("_ipps._tcp", ignoreCase = true) -> PrinterTransport.IPPS
                                type.contains("_ipp._tcp", ignoreCase = true) -> PrinterTransport.IPP
                                type.contains("_printer._tcp", ignoreCase = true) -> PrinterTransport.LPD
                                else -> PrinterTransport.RAW_PDL
                            }
                            val key = "$host:$port:$transport"
                            synchronized(this@WifiPrintEngine) {
                                if (!discoveredKeys.add(key)) return
                            }

                            val resource = info.attributes["rp"]
                                ?.toString(Charsets.UTF_8)
                                ?.trim()
                                ?.takeIf { it.isNotBlank() }
                                ?.let { "/" + it.trimStart('/') }
                                ?: "/ipp/print"
                            val fallback = DiscoveredPrinter(
                                name = info.serviceName,
                                host = host,
                                port = port,
                                transport = transport,
                                resource = when (transport) {
                                    PrinterTransport.IPP, PrinterTransport.IPPS -> resource
                                    PrinterTransport.LPD -> info.attributes["rp"]
                                        ?.toString(Charsets.UTF_8)?.trim()?.ifBlank { "lp" } ?: "lp"
                                    PrinterTransport.RAW_PDL -> "/ipp/print"
                                }
                            )
                            if (transport != PrinterTransport.IPP && transport != PrinterTransport.IPPS) {
                                onFound(fallback)
                                return
                            }

                            IppClient.queryPrinterAttributesAsync(
                                host, port, resource, secure = transport == PrinterTransport.IPPS
                            ) { result ->
                                val caps = result.capabilities
                                if (caps == null) {
                                    Log.i(TAG, "IPP capability query failed for $host:$port: ${result.error}")
                                    onFound(fallback)
                                } else {
                                    onFound(fallback.copy(
                                        name = caps.printerName?.takeIf { it.isNotBlank() } ?: fallback.name,
                                        capabilities = caps
                                    ))
                                }
                            }
                        }
                    })
                }
                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(regType: String) {}
                override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {
                    onError("Discovery failed for $regType: $errorCode")
                    try { nsdManager.stopServiceDiscovery(this) } catch (_: Exception) {}
                }
                override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {
                    try { nsdManager.stopServiceDiscovery(this) } catch (_: Exception) {}
                }
            }
            discoveryListeners.add(listener)
            try {
                nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (e: Exception) {
                Log.e(TAG, "Could not start $serviceType discovery", e)
                onError(e.message ?: "Discovery failed")
            }
        }
    }

    @Synchronized
    fun stopDiscovery() {
        discoveryListeners.toList().forEach {
            try { nsdManager.stopServiceDiscovery(it) } catch (_: Exception) {}
        }
        discoveryListeners.clear()
    }

    /** Print to RAW PDL, LPD, or IPP only when the printer advertises PCL support. */
    fun printBitmaps(
        bitmaps: List<Bitmap>,
        ipAddress: String,
        port: Int = RAW_PORT,
        transport: PrinterTransport = if (port == IPP_PORT) PrinterTransport.IPP else if (port == LPD_PORT) PrinterTransport.LPD else PrinterTransport.RAW_PDL,
        resource: String = "/ipp/print",
        isColor: Boolean = false,
        settings: PrintJobSettings = PrintJobSettings(isColor = isColor),
        originalPdfBytes: ByteArray? = null,
        rawPdlLanguage: String? = null,
        onDone: (Boolean, String?) -> Unit
    ) {
        Thread {
            try {
                require(bitmaps.isNotEmpty()) { "प्रिंट करने के लिए कोई पेज नहीं है" }
                when (transport) {
                    PrinterTransport.IPP, PrinterTransport.IPPS -> {
                        val secure = transport == PrinterTransport.IPPS
                        val query = IppClient.queryPrinterAttributes(ipAddress, port, resource, secure = secure)
                        val caps = query.capabilities
                            ?: throw IllegalStateException(query.error ?: "IPP printer capabilities could not be read")
                        val profile = caps.toCapabilityProfile()
                        if (isColor && caps.colorSupported != true) {
                            throw IllegalStateException("यह IPP प्रिंटर Color Printing सपोर्ट नहीं बताता")
                        }
                        val selectedFormat = IppPrintFormatSelector.select(profile, bitmaps.size, preferColor = isColor, registry = ajPrintEncoderRegistry)
                            ?: throw IllegalStateException(
                                "इस IPP प्रिंटर के लिए AJ Print का कोई लागू Encoder उपलब्ध नहीं है। " +
                                    "समर्थित फॉर्मेट: " +
                                    caps.documentFormats.joinToString().ifBlank { "जानकारी उपलब्ध नहीं" }
                            )
                        if (isColor && selectedFormat == PrintFormat.PCL5) {
                            throw IllegalStateException(
                                "इस प्रिंटर पर Color Printing के लिए कोई लागू Color Encoder उपलब्ध नहीं है। " +
                                    "PDF/JPEG/PNG Color सपोर्ट चाहिए।"
                            )
                        }
                        val advertisedMime = caps.documentFormats.firstOrNull {
                            PrintFormat.normalizeMimeType(it) in selectedFormat.mimeTypes
                                .map { PrintFormat.normalizeMimeType(it) }
                        } ?: throw IllegalStateException("चुना गया प्रिंट फॉर्मेट अब उपलब्ध नहीं है")
                        when (selectedFormat) {
                            PrintFormat.PCL5, PrintFormat.PWG_RASTER, PrintFormat.URF, PrintFormat.POSTSCRIPT -> {
                                val mode = if (selectedFormat == PrintFormat.POSTSCRIPT || !isColor) PrintColorMode.GRAYSCALE else PrintColorMode.COLOR
                                val payload = encodeWithRegisteredEncoder(selectedFormat, bitmaps, profile, settings, mode)
                                submitIppDocument(ipAddress, port, resource, payload, advertisedMime, secure, settings)
                            }
                            PrintFormat.PDF -> submitIppDocument(
                                ipAddress, port, resource,
                                originalPdfBytes ?: createPdfDocument(bitmaps, isColor),
                                advertisedMime, secure, settings
                            )
                            PrintFormat.JPEG -> submitIppDocument(
                                ipAddress, port, resource,
                                encodeBitmap(bitmaps.single(), Bitmap.CompressFormat.JPEG, isColor),
                                advertisedMime, secure, settings
                            )
                            PrintFormat.PNG -> submitIppDocument(
                                ipAddress, port, resource,
                                encodeBitmap(bitmaps.single(), Bitmap.CompressFormat.PNG, isColor),
                                advertisedMime, secure, settings
                            )
                            else -> throw IllegalStateException(
                                "AJ Print में ${selectedFormat.displayName} का वास्तविक Encoder अभी उपलब्ध नहीं है"
                            )
                        }
                    }
                    PrinterTransport.LPD, PrinterTransport.RAW_PDL -> {
                        val language = rawPdlLanguage?.takeIf { it.isNotBlank() }
                            ?: throw IllegalStateException("RAW/LPD प्रिंटर की भाषा चुनी नहीं गई है। प्रिंटर दोबारा चुनकर उसका सही PDL चुनें।")
                        val payload = encodeRawPdl(bitmaps, language, settings)
                        if (transport == PrinterTransport.LPD) {
                            submitLpd(ipAddress, port, resource.trim('/').ifBlank { "lp" }, payload)
                        } else {
                            Socket(ipAddress, port).use { socket ->
                                socket.soTimeout = 15000
                                socket.getOutputStream().use { out -> out.write(payload); out.flush() }
                            }
                        }
                    }
                }
                onDone(true, null)
            } catch (e: Exception) {
                Log.e(TAG, "Print failed: ${e.message}", e)
                onDone(false, e.message)
            }
        }.apply { name = "AJ-WiFi-Print"; isDaemon = true; start() }
    }

    /** Encode RAW/LPD only in the PDL explicitly selected for this printer. */
    private fun encodeRawPdl(bitmaps: List<Bitmap>, language: String, settings: PrintJobSettings): ByteArray {
        if (settings.isColor) {
            throw IllegalStateException("चुने गए RAW/LPD PDL encoders अभी monochrome हैं। Color के लिए समर्थित IPP PDF/JPEG/PNG printer चुनें।")
        }
        val format = when (language.uppercase()) {
            "PCL5", "PCL 5" -> PrintFormat.PCL5
            "ESC/POS" -> PrintFormat.ESC_POS
            "ZPL", "ZPL II" -> PrintFormat.ZPL_II
            "EPL", "EPL2" -> PrintFormat.EPL
            "TSPL", "TSPL2" -> PrintFormat.TSPL
            "CPCL" -> PrintFormat.CPCL
            "ESC/P" -> PrintFormat.ESC_P
            "IBM PROPRINTER", "PPDS" -> PrintFormat.IBM_PROPRINTER
            "HP-GL/2" -> PrintFormat.HPGL2
            else -> throw IllegalStateException("चुनी गई printer language समर्थित नहीं है: $language")
        }
        val profile = if (format == PrintFormat.PCL5) {
            com.ajprint.app.printing.core.PrinterCapabilityProfile(
                documentFormats = setOf("application/vnd.hp-pcl")
            )
        } else {
            com.ajprint.app.printing.core.PrinterCapabilityProfile(supportedLanguages = setOf(language))
        }
        val encoder = ajPrintEncoderRegistry.get(format)
            ?: throw IllegalStateException("इस printer language का encoder उपलब्ध नहीं है: $language")
        if (!encoder.canEncodeFor(profile)) {
            throw IllegalStateException("चुने गए printer language के लिए encoder capability validation विफल हुई")
        }
        val source = BitmapListDocumentSource(bitmaps)
        try {
            val output = ByteArrayOutputStream()
            val colorMode = if (settings.isColor) PrintColorMode.COLOR else PrintColorMode.MONOCHROME
            encoder.encode(source, profile, settings, RenderTarget(settings.targetDpi, settings.targetDpi, colorMode), output)
            return output.toByteArray()
        } finally {
            source.close()
        }
    }

    private fun encodeWithRegisteredEncoder(format: PrintFormat, bitmaps: List<Bitmap>,
        profile: com.ajprint.app.printing.core.PrinterCapabilityProfile, settings: PrintJobSettings,
        colorMode: PrintColorMode): ByteArray {
        val encoder = ajPrintEncoderRegistry.get(format) ?: throw IllegalStateException("Encoder unavailable: ${format.displayName}")
        if (!encoder.canEncodeFor(profile)) throw IllegalStateException("Printer did not advertise ${format.displayName}")
        val source = BitmapListDocumentSource(bitmaps)
        try {
            val output = ByteArrayOutputStream()
            val jobSettings = if (format == PrintFormat.POSTSCRIPT) settings.copy(isColor = false) else settings
            encoder.encode(source, profile, jobSettings, RenderTarget(settings.targetDpi, settings.targetDpi, colorMode), output)
            return output.toByteArray()
        } finally { source.close() }
    }
    private fun submitIppDocument(
        host: String,
        port: Int,
        resource: String,
        document: ByteArray,
        documentFormat: String,
        secure: Boolean,
        settings: PrintJobSettings
    ) {
        val path = "/" + resource.trimStart('/')
        val ipp = buildPrintJobRequest(host, port, path, document, documentFormat, secure, settings)
        val scheme = if (secure) "https" else "http"
        val connection = URL("$scheme://$host:$port$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10000
            connection.readTimeout = 20000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/ipp")
            connection.setRequestProperty("Accept", "application/ipp")
            connection.setFixedLengthStreamingMode(ipp.size)
            connection.outputStream.use { it.write(ipp) }
            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes() } ?: byteArrayOf()
            if (status !in 200..299 || response.size < 8) {
                throw IllegalStateException("IPP Print-Job failed (HTTP $status)")
            }
            val ippStatus = ((response[2].toInt() and 0xff) shl 8) or (response[3].toInt() and 0xff)
            if (ippStatus >= 0x0400) throw IllegalStateException("IPP printer rejected the job (status 0x${ippStatus.toString(16)})")
        } finally {
            connection.disconnect()
        }
    }

    /** RFC 1179 LPD job transfer, using the printer's advertised queue when available. */
    private fun submitLpd(host: String, port: Int, queue: String, document: ByteArray) {
        val safeHost = "ajprint"
        val control = "H$safeHost\nPajprint\nJajprint-job\nldfA001$safeHost\n".toByteArray(Charsets.US_ASCII)
        Socket(host, port).use { socket ->
            socket.soTimeout = 15000
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            fun command(bytes: ByteArray) {
                output.write(bytes); output.flush()
                val ack = input.read()
                if (ack != 0) throw IllegalStateException("LPD printer rejected request (ack=$ack)")
            }
            command(byteArrayOf(0x02) + "$queue\n".toByteArray(Charsets.US_ASCII))
            command(byteArrayOf(0x03) + "${document.size} dfA001$safeHost\n".toByteArray(Charsets.US_ASCII))
            output.write(document); output.write(0); output.flush()
            if (input.read() != 0) throw IllegalStateException("LPD printer rejected document data")
            command(byteArrayOf(0x02) + "${control.size} cfA001$safeHost\n".toByteArray(Charsets.US_ASCII))
            output.write(control); output.write(0); output.flush()
            if (input.read() != 0) throw IllegalStateException("LPD printer rejected control file")
        }
    }

    /** Encodes a single-page bitmap only when the IPP printer explicitly advertises that image format. */
    private fun encodeBitmap(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        isColor: Boolean
    ): ByteArray {
        val prepared = prepareColorMode(bitmap, isColor)
        try {
            val output = ByteArrayOutputStream()
            val quality = if (format == Bitmap.CompressFormat.JPEG) 95 else 100
            if (!prepared.compress(format, quality, output)) {
                throw IllegalStateException("Image encoding failed")
            }
            return output.toByteArray()
        } finally {
            prepared.recycle()
        }
    }

    private fun prepareColorMode(bitmap: Bitmap, isColor: Boolean): Bitmap {
        val normalized = UniversalRasterEncoder.normalizeForPrint(bitmap)
        if (isColor) return normalized
        val grayscale = Bitmap.createBitmap(normalized.width, normalized.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        Canvas(grayscale).drawBitmap(normalized, 0f, 0f, paint)
        normalized.recycle()
        return grayscale
    }

    /** Creates a multipage PDF fallback while preserving each rendered page's aspect ratio. */
    private fun createPdfDocument(bitmaps: List<Bitmap>, isColor: Boolean): ByteArray {
        require(bitmaps.isNotEmpty()) { "PDF में प्रिंट करने के लिए कोई पेज नहीं है" }
        val pdf = PdfDocument()
        try {
            bitmaps.forEachIndexed { index, bitmap ->
                val pageWidth = 595
                val pageHeight = (bitmap.height.toDouble() * pageWidth / bitmap.width)
                    .toInt().coerceIn(100, 2000)
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = pdf.startPage(pageInfo)
                page.canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                if (!isColor) {
                    paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                }
                page.canvas.drawBitmap(bitmap, null, Rect(0, 0, pageWidth, pageHeight), paint)
                pdf.finishPage(page)
            }
            val output = ByteArrayOutputStream()
            pdf.writeTo(output)
            return output.toByteArray()
        } finally {
            pdf.close()
        }
    }

    private fun intAttr(data: DataOutputStream, tag: Int, name: String, value: Int) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        data.writeByte(tag); data.writeShort(nameBytes.size); data.write(nameBytes)
        data.writeShort(4); data.writeInt(value)
    }

    private fun buildPrintJobRequest(
        host: String,
        port: Int,
        resource: String,
        document: ByteArray,
        documentFormat: String,
        secure: Boolean,
        settings: PrintJobSettings
    ): ByteArray {
        val attrs = ByteArrayOutputStream()
        val data = DataOutputStream(attrs)
        fun short(value: Int) { data.writeShort(value) }
        fun attr(tag: Int, name: String, value: String) {
            val n = name.toByteArray(Charsets.UTF_8)
            val v = value.toByteArray(Charsets.UTF_8)
            data.writeByte(tag); short(n.size); data.write(n); short(v.size); data.write(v)
        }
        data.writeByte(1); data.writeByte(1)
        short(0x0002)
        data.writeInt(1)
        data.writeByte(0x01)
        attr(0x47, "attributes-charset", "utf-8")
        attr(0x48, "attributes-natural-language", "en")
        attr(0x45, "printer-uri", "${if (secure) "ipps" else "ipp"}://$host:$port$resource")
        attr(0x42, "requesting-user-name", "AJPrint")
        attr(0x49, "document-format", documentFormat)
        if (settings.duplexMode == DuplexMode.BOTH_SIDES) attr(0x44, "sides", "two-sided-long-edge")
        when (settings.orientation) {
            Orientation.PORTRAIT -> intAttr(data, 0x23, "orientation-requested", 3)
            Orientation.LANDSCAPE -> intAttr(data, 0x23, "orientation-requested", 4)
            Orientation.AUTO -> Unit
        }
        val media = when (settings.paperSize.trim().lowercase()) {
            "a4" -> "iso_a4_210x297mm"
            "letter" -> "na_letter_8.5x11in"
            "legal" -> "na_legal_8.5x14in"
            "4x6" -> "oe_photo-4x6in"
            else -> null
        }
        if (media != null) attr(0x44, "media", media)
        val resolution = ByteArrayOutputStream().also { bytes ->
            val out = DataOutputStream(bytes)
            out.writeInt(settings.targetDpi); out.writeInt(settings.targetDpi); out.writeByte(3)
        }.toByteArray()
        data.writeByte(0x32)
        val resolutionName = "printer-resolution".toByteArray(Charsets.UTF_8)
        data.writeShort(resolutionName.size); data.write(resolutionName)
        data.writeShort(resolution.size); data.write(resolution)
        data.writeByte(0x03)
        data.write(document)
        return attrs.toByteArray()
    }
}
