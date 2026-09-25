package com.ajprint.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine
import com.ajprint.app.utils.PdfRenderHelper
import com.ajprint.app.utils.PrinterPrefs

class PrintPreviewActivity : AppCompatActivity() {

    private var fileUri: Uri? = null
    private var pendingBitmaps: List<Bitmap>? = null
    private var pendingUsbDevice: UsbDevice? = null

    private val printerSelectLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult
            when (data.getStringExtra("PRINTER_TYPE")) {
                "USB" -> PrinterPrefs.saveUsbPrinter(this)
                "WIFI" -> PrinterPrefs.saveWifiPrinter(
                    this,
                    data.getStringExtra("PRINTER_NAME") ?: "WiFi Printer",
                    data.getStringExtra("PRINTER_IP") ?: "",
                    data.getIntExtra("PRINTER_PORT", 9100)
                )
            }
            updateSelectedPrinterLabel()
        }
    }

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != "com.ajprint.app.USB_PERMISSION") return
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            val device = pendingUsbDevice
            val bitmaps = pendingBitmaps
            if (granted && device != null && bitmaps != null) {
                UsbOtgPrintEngine(this@PrintPreviewActivity)
                    .printBitmaps(device, bitmaps) { success, error -> showResult(success, error) }
            } else {
                Toast.makeText(this@PrintPreviewActivity, "USB परमिशन नहीं मिली", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_preview)

        val filter = IntentFilter("com.ajprint.app.USB_PERMISSION")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbPermissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbPermissionReceiver, filter)
        }

        val uriString = intent.getStringExtra("FILE_URI")
        if (uriString != null) {
            fileUri = Uri.parse(uriString)
            loadPreview(fileUri!!)

            findViewById<Button>(R.id.btnPrint).setOnClickListener { printDocument() }
            findViewById<Button>(R.id.btnChoosePrinter).setOnClickListener {
                printerSelectLauncher.launch(Intent(this, PrinterSelectActivity::class.java))
            }
            updateSelectedPrinterLabel()
        } else {
            Toast.makeText(this, "फाइल नहीं मिली", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun updateSelectedPrinterLabel() {
        val label = when (PrinterPrefs.getType(this)) {
            "USB" -> "🔌 USB प्रिंटर चुना गया"
            "WIFI" -> "📶 ${PrinterPrefs.getName(this)}"
            else -> "प्रिंटर चुना नहीं गया — 'बदलें' दबाएं"
        }
        findViewById<TextView>(R.id.tvSelectedPrinter).text = label
    }

    private fun loadPreview(uri: Uri) {
        try {
            val pfd = contentResolver.openFileDescriptor(uri, "r")
            val bitmap = PdfRenderHelper(this).generatePreviewBitmap(pfd, 0)
            bitmap?.let { findViewById<ImageView>(R.id.previewImageView).setImageBitmap(it) }
        } catch (e: Exception) {
            Toast.makeText(this, "प्रीव्यू फेल: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun printDocument() {
        val uri = fileUri ?: return
        val pfd = contentResolver.openFileDescriptor(uri, "r")
        val bitmaps = PdfRenderHelper(this).renderPdfToBitmaps(pfd)

        if (bitmaps.isEmpty()) {
            Toast.makeText(this, "प्रिंट के लिए कुछ नहीं मिला", Toast.LENGTH_SHORT).show()
            return
        }

        when (PrinterPrefs.getType(this)) {
            "USB" -> {
                val device = UsbOtgPrintEngine(this).findPrinterDevice()
                if (device == null) {
                    Toast.makeText(this, "USB प्रिंटर कनेक्ट नहीं है", Toast.LENGTH_SHORT).show()
                    return
                }
                val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                if (usbManager.hasPermission(device)) {
                    UsbOtgPrintEngine(this).printBitmaps(device, bitmaps) { success, error -> showResult(success, error) }
                } else {
                    pendingUsbDevice = device
                    pendingBitmaps = bitmaps
                    UsbOtgPrintEngine(this).requestPermissionAndPrint(device, bitmaps) { _, _ -> }
                }
            }
            "WIFI" -> {
                val ip = PrinterPrefs.getIp(this)
                val port = PrinterPrefs.getPort(this)
                if (ip.isNullOrEmpty()) {
                    Toast.makeText(this, "WiFi प्रिंटर की जानकारी नहीं मिली", Toast.LENGTH_SHORT).show()
                    return
                }
                WifiPrintEngine(this).printBitmaps(bitmaps, ip, port) { success, error ->
                    runOnUiThread { showResult(success, error) }
                }
            }
            else -> {
                Toast.makeText(this, "पहले 'बदलें' दबाकर प्रिंटर चुनें", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showResult(success: Boolean, error: String?) {
        runOnUiThread {
            val msg = if (success) "प्रिंट भेज दिया ✅" else "प्रिंट फेल ❌: $error"
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        unregisterReceiver(usbPermissionReceiver)
        super.onDestroy()
    }
}
