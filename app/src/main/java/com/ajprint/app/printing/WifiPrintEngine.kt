package com.ajprint.app.printing

import android.content.Context
import android.graphics.Bitmap
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.ajprint.app.utils.EscPosHelper
import com.ajprint.app.utils.IppClient
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

enum class PrinterTransport { RAW_PDL, IPP }

data class DiscoveredPrinter(
    val name: String,
    val host: String,
    val port: Int,
    val transport: PrinterTransport = if (port == 631) PrinterTransport.IPP else PrinterTransport.RAW_PDL,
    val capabilities: IppClient.PrinterCapabilities? = null
) {
    fun displayName(): String {
        val model = capabilities?.makeAndModel?.takeIf { it.isNotBlank() }
        val resolvedName = capabilities?.printerName?.takeIf { it.isNotBlank() } ?: name
        val identity = model?.let { "$resolvedName — $it" } ?: resolvedName
        val featureText = capabilities?.summary()
        return if (featureText.isNullOrBlank()) {
            "$identity ($host:$port)"
        } else {
            "$identity ($host:$port) · $featureText"
        }
    }
}

class WifiPrintEngine(private val context: Context) {
    companion object {
        private const val TAG = "AJ_WIFI"
        private const val RAW_PORT = 9100
        private const val IPP_PORT = 631
    }

    private val nsdManager by lazy { context.getSystemService(Context.NSD_SERVICE) as NsdManager }
    private val discoveryListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val discoveredKeys = mutableSetOf<String>()

    /** Discover raw PDL and IPP services; query IPP attributes before reporting capability data. */
    @Synchronized
    fun discoverPrinters(onFound: (DiscoveredPrinter) -> Unit, onError: (String) -> Unit) {
        stopDiscovery()
        discoveredKeys.clear()
        listOf("_pdl-datastream._tcp.", "_ipp._tcp.").forEach { serviceType ->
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
                            val isIpp = info.serviceType?.contains("_ipp._tcp", ignoreCase = true) == true
                            val transport = if (isIpp) PrinterTransport.IPP else PrinterTransport.RAW_PDL
                            val key = "$host:$port:$transport"
                            synchronized(this@WifiPrintEngine) {
                                if (!discoveredKeys.add(key)) return
                            }

                            val fallback = DiscoveredPrinter(info.serviceName, host, port, transport)
                            if (!isIpp) {
                                onFound(fallback)
                                return
                            }

                            val resource = info.attributes["rp"]
                                ?.toString(Charsets.UTF_8)
                                ?.trim()
                                ?.takeIf { it.isNotBlank() }
                                ?.let { "/" + it.trimStart('/') }
                                ?: "/ipp/print"
                            IppClient.queryPrinterAttributesAsync(host, port, resource) { result ->
                                val caps = result.capabilities
                                if (caps == null) {
                                    Log.i(TAG, "IPP capability query failed for $host:$port: ${result.error}")
                                    onFound(fallback)
                                } else {
                                    val printer = fallback.copy(
                                        name = caps.printerName?.takeIf { it.isNotBlank() } ?: fallback.name,
                                        capabilities = caps
                                    )
                                    onFound(printer)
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

    /**
     * RAW ports receive PCL directly. IPP is used only after querying the printer
     * and confirming that its advertised document formats include PCL.
     */
    fun printBitmaps(
        bitmaps: List<Bitmap>,
        ipAddress: String,
        port: Int = RAW_PORT,
        onDone: (Boolean, String?) -> Unit
    ) {
        Thread {
            try {
                val document = ByteArrayOutputStream()
                bitmaps.forEach { document.write(EscPosHelper.bitmapToPclRaster(it)) }
                val bytes = document.toByteArray()
                if (port == IPP_PORT) {
                    val query = IppClient.queryPrinterAttributes(ipAddress, port)
                    val caps = query.capabilities
                        ?: throw IllegalStateException(query.error ?: "IPP printer capabilities could not be read")
                    if (!caps.supportsPcl) {
                        throw IllegalStateException(
                            "यह IPP प्रिंटर PCL सपोर्ट घोषित नहीं करता। उसके समर्थित फॉर्मेट के लिए अलग प्रिंटिंग रास्ता चाहिए।"
                        )
                    }
                    submitIppPcl(ipAddress, port, bytes)
                } else {
                    Socket(ipAddress, port).use { socket ->
                        socket.soTimeout = 15000
                        socket.getOutputStream().use { out -> out.write(bytes); out.flush() }
                    }
                }
                onDone(true, null)
            } catch (e: Exception) {
                Log.e(TAG, "Print failed: ${e.message}", e)
                onDone(false, e.message)
            }
        }.apply { name = "AJ-WiFi-Print"; isDaemon = true; start() }
    }

    private fun submitIppPcl(host: String, port: Int, document: ByteArray) {
        val ipp = buildPrintJobRequest(host, port, document)
        val connection = URL("http://$host:$port/ipp/print").openConnection() as HttpURLConnection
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

    private fun buildPrintJobRequest(host: String, port: Int, document: ByteArray): ByteArray {
        val attrs = ByteArrayOutputStream()
        val data = DataOutputStream(attrs)
        fun short(value: Int) { data.writeShort(value) }
        fun attr(tag: Int, name: String, value: String) {
            val n = name.toByteArray(Charsets.UTF_8)
            val v = value.toByteArray(Charsets.UTF_8)
            data.writeByte(tag); short(n.size); data.write(n); short(v.size); data.write(v)
        }
        data.writeByte(1); data.writeByte(1) // IPP/1.1
        short(0x0002) // Print-Job
        data.writeInt(1)
        data.writeByte(0x01) // operation attributes
        attr(0x47, "attributes-charset", "utf-8")
        attr(0x48, "attributes-natural-language", "en")
        attr(0x45, "printer-uri", "ipp://$host:$port/ipp/print")
        attr(0x42, "requesting-user-name", "AJPrint")
        attr(0x49, "document-format", "application/vnd.hp-PCL")
        data.writeByte(0x03) // end attributes
        data.write(document)
        return attrs.toByteArray()
    }
}
