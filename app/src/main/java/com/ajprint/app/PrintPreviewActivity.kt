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
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine
import com.ajprint.app.utils.PdfRenderHelper
import com.ajprint.app.utils.PendingBitmapHolder
import com.ajprint.app.utils.PrinterPrefs
import com.google.android.material.bottomsheet.BottomSheetDialog

class PrintPreviewActivity : BaseActivity() {

    private var allBitmaps: List<Bitmap> = emptyList()
    private var currentPage = 0
    private var copies = 1
    private var pageRangeText = ""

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

        // सोर्स: या तो PDF/Image URI से, या WebPrintActivity से भेजे bitmaps से
        if (intent.getStringExtra("SOURCE_TYPE") == "WEBPAGE_BITMAPS") {
            allBitmaps = PendingBitmapHolder.bitmaps ?: emptyList()
            PendingBitmapHolder.bitmaps = null
        } else {
            val uriString = intent.getStringExtra("FILE_URI")
            if (uriString != null) {
                val pfd = contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
                allBitmaps = PdfRenderHelper(this).renderPdfToBitmaps(pfd)
            }
        }

        if (allBitmaps.isEmpty()) {
            Toast.makeText(this, getString(R.string.error_no_file), Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        showPage(0)

        findViewById<Button>(R.id.btnPrevPage).setOnClickListener {
            if (currentPage > 0) showPage(currentPage - 1)
        }
        findViewById<Button>(R.id.btnNextPage).setOnClickListener {
            if (currentPage < allBitmaps.size - 1) showPage(currentPage + 1)
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettingsSheet() }
        findViewById<Button>(R.id.btnChoosePrinter).setOnClickListener {
            printerSelectLauncher.launch(Intent(this, PrinterSelectActivity::class.java))
        }
        findViewById<Button>(R.id.btnPrint).setOnClickListener { printDocument() }

        updateSelectedPrinterLabel()
    }

    private fun showPage(index: Int) {
        currentPage = index
        findViewById<ImageView>(R.id.previewImageView).setImageBitmap(allBitmaps[index])
        findViewById<TextView>(R.id.tvPageIndicator).text =
            getString(R.string.page_indicator, index + 1, allBitmaps.size)
    }

    private fun openSettingsSheet() {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_settings, null)
        dialog.setContentView(view)

        val etCopies = view.findViewById<EditText>(R.id.etCopies)
        val etRange = view.findViewById<EditText>(R.id.etPageRange)
        etCopies.setText(copies.toString())
        etRange.setText(pageRangeText)

        view.findViewById<Button>(R.id.btnConfirmPrint).setOnClickListener {
            copies = etCopies.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1
            pageRangeText = etRange.text.toString().trim()
            dialog.dismiss()
        }
        dialog.show()
    }

    /** "1-3, 5" जैसी रेंज को असली पेज-नंबर्स (1-indexed) की लिस्ट में बदलना */
    private fun parsePageRange(range: String, totalPages: Int): List<Int> {
        if (range.isEmpty() || range.equals("all", ignoreCase = true)) {
            return (1..totalPages).toList()
        }
        val pages = mutableSetOf<Int>()
        range.split(",").forEach { part ->
            val trimmed = part.trim()
            if (trimmed.contains("-")) {
                val (start, end) = trimmed.split("-").map { it.trim().toIntOrNull() ?: 0 }
                if (start in 1..totalPages && end in start..totalPages) pages.addAll(start..end)
            } else {
                trimmed.toIntOrNull()?.let { if (it in 1..totalPages) pages.add(it) }
            }
        }
        return if (pages.isEmpty()) (1..totalPages).toList() else pages.sorted()
    }

    private fun buildFinalBitmaps(): List<Bitmap> {
        val selectedIndices = parsePageRange(pageRangeText, allBitmaps.size)
        val selected = selectedIndices.map { allBitmaps[it - 1] }
        val final = mutableListOf<Bitmap>()
        repeat(copies) { final.addAll(selected) }
        return final
    }

    private fun updateSelectedPrinterLabel() {
        val label = when (PrinterPrefs.getType(this)) {
            "USB" -> "🔌 USB प्रिंटर चुना गया"
            "WIFI" -> "📶 ${PrinterPrefs.getName(this)}"
            else -> getString(R.string.no_printer_selected)
        }
        findViewById<TextView>(R.id.tvSelectedPrinter).text = label
    }

    private fun printDocument() {
        val bitmaps = buildFinalBitmaps()
        if (bitmaps.isEmpty()) {
            Toast.makeText(this, getString(R.string.error_no_file), Toast.LENGTH_SHORT).show()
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
                WifiPrintEngine(this).printBitmaps(bitmaps, ip, port) { success, error -> showResult(success, error) }
            }
            else -> Toast.makeText(this, "पहले 'बदलें' दबाकर प्रिंटर चुनें", Toast.LENGTH_SHORT).show()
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
