package com.ajprint.app.printing

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.print.PrintAttributes
import android.printservice.PrintJob
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import android.util.Base64
import android.util.Log
import android.os.Handler
import android.os.Looper
import com.ajprint.app.utils.PdfRenderHelper
import com.ajprint.app.printing.core.PrinterLanguageDetector
import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.PrintColorMode
import com.ajprint.app.printing.encoders.BitmapListDocumentSource
import com.ajprint.app.printing.encoders.Pcl5RasterPrintEncoder
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Android system Print Service. It advertises only DNS-SD printers whose
 * command-set TXT record explicitly identifies PCL 5. PDL discovery alone
 * does not identify a wire language and is not enough to safely send a job.
 */
class AjPrintService : PrintService() {
    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession = AjPrinterDiscoverySession()

    override fun onPrintJobQueued(printJob: PrintJob) {
        if (!printJob.start()) {
            printJob.fail("AJ Print could not start this print job")
            return
        }
        Thread {
            var bitmaps = emptyList<android.graphics.Bitmap>()
            try {
                val printerId = printJob.info.printerId
                    ?: throw IllegalArgumentException("No printer selected")
                val endpoint = decodeEndpoint(printerId.localId)
                    ?: throw IllegalArgumentException("Invalid printer endpoint")
                val pfd = printJob.document.data
                    ?: throw IllegalStateException("Print document data is unavailable")
                bitmaps = try {
                    PdfRenderHelper(this).renderPdfToBitmaps(pfd)
                } finally {
                    pfd.close()
                }
                if (bitmaps.isEmpty()) throw IllegalStateException("Document has no printable pages")
                val capabilities = PrinterCapabilityProfile(
                    documentFormats = setOf("application/vnd.hp-pcl")
                )
                val encoder = Pcl5RasterPrintEncoder()
                if (!encoder.canEncodeFor(capabilities)) {
                    throw IllegalStateException("PCL 5 encoder is not available for this print job")
                }
                val source = BitmapListDocumentSource(bitmaps)
                try {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(endpoint.first, endpoint.second), CONNECT_TIMEOUT_MS)
                        socket.soTimeout = READ_TIMEOUT_MS
                        socket.getOutputStream().use { output ->
                            encoder.encode(
                                source,
                                capabilities,
                                PrintJobSettings(isColor = false, targetDpi = 150),
                                RenderTarget(150, 150, PrintColorMode.MONOCHROME),
                                output
                            )
                        }
                    }
                } finally {
                    source.close()
                }
                Handler(Looper.getMainLooper()).post { if (!printJob.isCancelled) printJob.complete() }
            } catch (e: Exception) {
                Log.e(TAG, "System print job failed", e)
                Handler(Looper.getMainLooper()).post {
                    if (!printJob.isCancelled && !printJob.isCompleted) {
                        printJob.fail(e.message ?: "Printing failed. Check printer protocol and connection.")
                    }
                }
            } finally {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            }
        }.apply { name = "AJ-System-Print"; isDaemon = true; start() }
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        printJob.cancel()
    }

    private fun decodeEndpoint(localId: String): Pair<String, Int>? = try {
        val decoded = String(Base64.decode(localId, Base64.NO_WRAP), StandardCharsets.UTF_8)
        val split = decoded.lastIndexOf('|')
        if (split <= 0) null else decoded.substring(0, split) to decoded.substring(split + 1).toInt()
    } catch (_: Exception) {
        null
    }

    private inner class AjPrinterDiscoverySession : PrinterDiscoverySession() {
        private val manager = getSystemService(Context.NSD_SERVICE) as NsdManager
        private val seen = mutableSetOf<String>()
        private var listener: NsdManager.DiscoveryListener? = null
        private var discovering = false

        override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
            if (discovering) return
            discovering = true
            seen.clear()
            val current = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    if (service.serviceType != PDL_SERVICE_TYPE) return
                    manager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            Log.w(TAG, "Printer resolve failed: $errorCode")
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            if (info.port !in 1..65535) return
                            val commandSet = info.attributes[COMMAND_SET_ATTRIBUTE]
                                ?.toString(StandardCharsets.UTF_8)
                                ?.trim()
                                .orEmpty()
                            // PCL XL is not PCL 5. Never send PCL 5 raster to a PCL XL-only device.
                            if (!supportsPcl5(commandSet)) {
                                Log.i(TAG, "Skipping ${info.serviceName}: unsupported or unknown command set '$commandSet'")
                                return
                            }
                            val localId = Base64.encodeToString(
                                "$host|${info.port}".toByteArray(StandardCharsets.UTF_8),
                                Base64.NO_WRAP
                            )
                            if (!seen.add(localId)) return
                            val id = generatePrinterId(localId)
                            val capabilities = PrinterCapabilitiesInfo.Builder(id)
                                .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                                .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                                .addResolution(PrintAttributes.Resolution("150dpi", "150dpi", 150, 150), true)
                                .setColorModes(PrintAttributes.COLOR_MODE_MONOCHROME, PrintAttributes.COLOR_MODE_MONOCHROME)
                                .setDuplexModes(PrintAttributes.DUPLEX_MODE_NONE, PrintAttributes.DUPLEX_MODE_NONE)
                                .build()
                            val printer = PrinterInfo.Builder(
                                id,
                                "${info.serviceName.ifBlank { "Network Printer ($host)" }} (PCL 5)",
                                PrinterInfo.STATUS_IDLE
                            ).setCapabilities(capabilities).build()
                            addPrinters(listOf(printer))
                        }
                    })
                }
                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.e(TAG, "Printer discovery failed: $errorCode")
                    discovering = false
                    try { manager.stopServiceDiscovery(this) } catch (_: Exception) {}
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    try { manager.stopServiceDiscovery(this) } catch (_: Exception) {}
                }
            }
            listener = current
            try {
                manager.discoverServices(PDL_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, current)
            } catch (e: Exception) {
                discovering = false
                Log.e(TAG, "Could not start discovery", e)
            }
        }

        override fun onStopPrinterDiscovery() {
            listener?.let { try { manager.stopServiceDiscovery(it) } catch (_: Exception) {} }
            listener = null
            discovering = false
        }

        override fun onValidatePrinters(printerIds: MutableList<PrinterId>) {}
        override fun onStartPrinterStateTracking(printerId: PrinterId) {}
        override fun onStopPrinterStateTracking(printerId: PrinterId) {}
        override fun onDestroy() { onStopPrinterDiscovery() }
    }

    companion object {
        private const val TAG = "AJ_PRINT_SERVICE"
        private const val PDL_SERVICE_TYPE = "_pdl-datastream._tcp."
        private const val COMMAND_SET_ATTRIBUTE = "cmd"
        private const val CONNECT_TIMEOUT_MS = 8000
        private const val READ_TIMEOUT_MS = 15000

        internal fun supportsPcl5(commandSet: String): Boolean =
            PrinterLanguageDetector.supportsPcl5(commandSet)
    }
}