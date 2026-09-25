package com.ajprint.app.printing

import android.content.Context
import android.graphics.Bitmap
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.ajprint.app.utils.EscPosHelper
import java.net.Socket

data class DiscoveredPrinter(val name: String, val host: String, val port: Int)

class WifiPrintEngine(private val context: Context) {

    companion object {
        private const val TAG = "AJ_WIFI"
        private const val RAW_PORT = 9100 // JetDirect/AppSocket — ज़्यादातर लेज़र/इंकजेट प्रिंटर सपोर्ट करते हैं
    }

    private val nsdManager by lazy { context.getSystemService(Context.NSD_SERVICE) as NsdManager }
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    /**
     * नेटवर्क पर _pdl-datastream._tcp (raw port 9100) और _ipp._tcp सर्विस अनाउंस करने वाले
     * प्रिंटर ढूंढना — यही वो mDNS/Bonjour डिस्कवरी है जो NokoPrint जैसे ऐप "ऑटो-डिटेक्ट" के लिए करते हैं।
     */
    fun discoverPrinters(onFound: (DiscoveredPrinter) -> Unit, onError: (String) -> Unit) {
        val serviceType = "_pdl-datastream._tcp."

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}

            override fun onServiceFound(service: NsdServiceInfo) {
                nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        Log.e(TAG, "Resolve failed: $errorCode")
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        onFound(DiscoveredPrinter(info.serviceName, info.host.hostAddress ?: "", info.port))
                    }
                })
            }

            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(regType: String) {}
            override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {
                onError("Discovery start failed: $errorCode")
            }
            override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {}
        }

        discoveryListener = listener
        nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopDiscovery() {
        discoveryListener?.let {
            try { nsdManager.stopServiceDiscovery(it) } catch (e: Exception) { /* पहले से रुकी हो सकती है */ }
        }
        discoveryListener = null
    }

    /** raw socket (port 9100) पर सीधे raster डेटा भेजना — कोई driver install करने की ज़रूरत नहीं */
    fun printBitmaps(bitmaps: List<Bitmap>, ipAddress: String, port: Int = RAW_PORT, onDone: (Boolean, String?) -> Unit) {
        Thread {
            try {
                Socket(ipAddress, port).use { socket ->
                    socket.getOutputStream().use { out ->
                        for (bitmap in bitmaps) {
                            val data = EscPosHelper.bitmapToPclRaster(bitmap)
                            out.write(data)
                        }
                        out.flush()
                    }
                }
                onDone(true, null)
            } catch (e: Exception) {
                Log.e(TAG, "Print failed: ${e.message}")
                onDone(false, e.message)
            }
        }.start()
    }
}
