package com.ajprint.app.utils

import android.util.Log
import java.io.DataOutputStream
import java.net.Socket
import java.nio.charset.Charset

/** बेसिक IPP (Internet Printing Protocol) क्लाइंट — पहला कदम: सिर्फ कनेक्शन टेस्ट */
object IppClient {
    private const val TAG = "AJ_IPP"

    /** प्रिंटर से "Get-Printer-Attributes" पूछकर देखना कि वो IPP समझता है या नहीं */
    fun testConnection(ip: String, port: Int = 631, onResult: (Boolean, String?) -> Unit) {
        Thread {
            try {
                val request = buildGetPrinterAttributesRequest(ip)
                Socket(ip, port).use { socket ->
                    socket.soTimeout = 8000
                    val out = DataOutputStream(socket.getOutputStream())

                    // HTTP हेडर + IPP बॉडी
                    val httpHeader = "POST / HTTP/1.1\r\n" +
                            "Host: $ip:$port\r\n" +
                            "Content-Type: application/ipp\r\n" +
                            "Content-Length: ${request.size}\r\n" +
                            "Connection: close\r\n\r\n"
                    out.write(httpHeader.toByteArray(Charsets.US_ASCII))
                    out.write(request)
                    out.flush()

                    val response = socket.getInputStream().readBytes()
                    val responseText = String(response, Charset.forName("ISO-8859-1"))

                    Log.d(TAG, "IPP response size: ${response.size}")

                    if (responseText.contains("200 OK") || responseText.contains("application/ipp")) {
                        // बहुत आसान तरीके से प्रिंटर का नाम निकालने की कोशिश (अगर मिल जाए)
                        val printerName = extractPrinterName(response)
                        onResult(true, printerName)
                    } else {
                        onResult(false, "Printer ने IPP response नहीं दिया")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "IPP test failed: ${e.message}")
                onResult(false, e.message)
            }
        }.start()
    }

    /** Get-Printer-Attributes की IPP बाइनरी रिक्वेस्ट बनाना (IPP v1.1) */
    private fun buildGetPrinterAttributesRequest(ip: String): ByteArray {
        val body = ArrayList<Byte>()

        fun writeShort(v: Int) { body.add((v shr 8).toByte()); body.add(v.toByte()) }
        fun writeString(s: String) { s.toByteArray(Charsets.US_ASCII).forEach { body.add(it) } }
        fun writeAttribute(tag: Int, name: String, value: String) {
            body.add(tag.toByte())
            writeShort(name.length); writeString(name)
            writeShort(value.length); writeString(value)
        }

        // version 1.1
        body.add(0x01); body.add(0x01)
        // operation-id: Get-Printer-Attributes = 0x0B
        writeShort(0x000B)
        // request-id
        writeShort(0x0001); writeShort(0x0000)

        // operation-attributes-tag
        body.add(0x01)
        writeAttribute(0x47, "attributes-charset", "utf-8")          // charset tag
        writeAttribute(0x48, "attributes-natural-language", "en")    // naturalLanguage tag
        writeAttribute(0x45, "printer-uri", "ipp://$ip/ipp/print")   // uri tag
        writeAttribute(0x42, "requesting-user-name", "AJPrint")      // nameWithoutLanguage tag

        // end-of-attributes-tag
        body.add(0x03.toByte())

        return body.toByteArray()
    }

    private fun extractPrinterName(response: ByteArray): String? {
        val text = String(response, Charset.forName("ISO-8859-1"))
        val marker = "printer-name"
        val idx = text.indexOf(marker)
        if (idx == -1) return null
        // नाम वाली value आमतौर पर marker के कुछ बाइट्स बाद, readable ASCII के तौर पर मिलती है
        val after = text.substring(idx + marker.length)
        val cleaned = after.filter { it.code in 32..126 }.trim()
        return cleaned.take(40).trim().ifBlank { null }
    }
}
