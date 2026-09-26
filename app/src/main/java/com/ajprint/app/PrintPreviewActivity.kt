package com.ajprint.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ajprint.app.printing.*
import com.ajprint.app.utils.LocaleHelper
import com.ajprint.app.utils.PageComposer
import com.ajprint.app.utils.PdfRenderHelper
import com.ajprint.app.utils.PendingBitmapHolder
import com.ajprint.app.utils.PrinterPrefs
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

class PrintPreviewActivity : BaseActivity() {

    private var allBitmaps: List<Bitmap> = emptyList()
    private var settings = PrintJobSettings()
    private val selectedPagesSet = mutableSetOf<Int>()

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

        loadSource()

        if (allBitmaps.isEmpty()) {
            Toast.makeText(this, getString(R.string.error_no_file), Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setupPager()
        updateSummary()
        updateSelectedPrinterLabel()

        findViewById<Button>(R.id.btnLanguage).setOnClickListener {
            val current = LocaleHelper.getSavedLanguage(this)
            LocaleHelper.saveLanguage(this, LocaleHelper.nextLanguage(current))
            recreate()
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettingsSheet() }
        findViewById<LinearLayout>(R.id.rowChoosePrinter).setOnClickListener {
            printerSelectLauncher.launch(Intent(this, PrinterSelectActivity::class.java))
        }
        findViewById<Button>(R.id.btnPrint).setOnClickListener { printDocument() }
    }

    /** सोर्स या तो PDF/इमेज URI से आता है, या WebPrintActivity से भेजे bitmaps से */
    private fun loadSource() {
        if (intent.getStringExtra("SOURCE_TYPE") == "WEBPAGE_BITMAPS") {
            allBitmaps = PendingBitmapHolder.bitmaps ?: emptyList()
            PendingBitmapHolder.bitmaps = null
            return
        }

        val uriString = intent.getStringExtra("FILE_URI") ?: return
        val uri = Uri.parse(uriString)
        val mimeType = contentResolver.getType(uri) ?: ""

        if (mimeType.startsWith("image/")) {
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)?.let { allBitmaps = listOf(it) }
            }
        } else {
            val pfd = contentResolver.openFileDescriptor(uri, "r")
            allBitmaps = PdfRenderHelper(this).renderPdfToBitmaps(pfd)
        }
    }

    private fun setupPager() {
        val recyclerView = findViewById<RecyclerView>(R.id.pageRecyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        val itemWidthPx = (resources.displayMetrics.widthPixels / 2.2).toInt() // एक साथ ~2 पूरे पेज दिखेंगे
        recyclerView.adapter = PdfPageAdapter(
            pages = allBitmaps,
            itemWidthPx = itemWidthPx,
            selectedPages = selectedPagesSet,
            isSelectionMode = { settings.pageMode == PageMode.SELECTED },
            onSelectionChanged = { updateSummary() }
        )
    }

    private fun updateSummary() {
        findViewById<TextView>(R.id.tvSummaryPaper).text =
            "${settings.paperSize} | ${orientationLabel(settings.orientation)}"
        findViewById<TextView>(R.id.tvSummaryLayout).text =
            "${scalingLabel(settings.pageScaling)} | ${marginLabel(settings.margin)} | ${positionLabel(settings.position)}"
        findViewById<TextView>(R.id.tvSummaryCopies).text =
            "Copies: ${settings.copies} | ${pageModeLabel(settings.pageMode, settings.customRange)}"
    }

    private fun orientationLabel(o: Orientation) = when (o) { Orientation.LANDSCAPE -> "Landscape"; else -> "Portrait" }
    private fun scalingLabel(s: PageScaling) = when (s) {
        PageScaling.ACTUAL_SIZE -> "Actual size"; PageScaling.SCALE_TO_FIT -> "Scale to fit"
        PageScaling.SHRINK_TO_FIT -> "Shrink to fit"; PageScaling.CUSTOM -> "Custom scaling"
    }
    private fun marginLabel(m: Margin) = when (m) {
        Margin.NO_MARGIN -> "No margins"; Margin.PRINTABLE_AREA -> "Printable area"
        Margin.NARROW -> "Narrow margin"; Margin.NORMAL -> "Normal margin"; Margin.WIDE -> "Wide margin"
    }
    private fun positionLabel(p: GridPosition) = p.name.lowercase().replace("_", " ")
        .replaceFirstChar { it.uppercase() }
    private fun pageModeLabel(mode: PageMode, range: String) = when (mode) {
        PageMode.ALL -> "All"; PageMode.ODD -> "Odd"; PageMode.EVEN -> "Even"
        PageMode.RANGE -> range.ifBlank { "All" }
        PageMode.SELECTED -> "${selectedPagesSet.size} selected"
    }

    private fun openSettingsSheet() {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_settings, null)
        dialog.setContentView(view)
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.let { BottomSheetBehavior.from(it).apply {
                state = BottomSheetBehavior.STATE_EXPANDED
                skipCollapsed = true
            } }
        }

        val etCopies = view.findViewById<EditText>(R.id.etCopies)
        val etRange = view.findViewById<EditText>(R.id.etPageRange)
        val rgPages = view.findViewById<RadioGroup>(R.id.rgPages)
        val etCustomScale = view.findViewById<EditText>(R.id.etCustomScale)
        val rgScaling = view.findViewById<RadioGroup>(R.id.rgScaling)
        val spinnerMargin = view.findViewById<Spinner>(R.id.spinnerMargin)
        val spinnerPosition = view.findViewById<Spinner>(R.id.spinnerPosition)

        etCopies.setText(settings.copies.toString())
        etRange.setText(settings.customRange)
        etRange.isEnabled = settings.pageMode == PageMode.RANGE
        rgPages.setOnCheckedChangeListener { _, checkedId ->
            etRange.isEnabled = checkedId == R.id.rbPagesRange
        }

        etCustomScale.setText(settings.customScalePercent.toString())
        etCustomScale.isEnabled = settings.pageScaling == PageScaling.CUSTOM
        rgScaling.setOnCheckedChangeListener { _, checkedId ->
            etCustomScale.isEnabled = checkedId == R.id.rbCustomScale
        }

        val marginOptions = listOf("No Margin", "By Printable Area", "Narrow", "Normal", "Wide")
        spinnerMargin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, marginOptions)
        spinnerMargin.setSelection(Margin.entries.indexOf(settings.margin))

        val positionOptions = listOf("Top Left", "Top Middle", "Top Right", "Middle Left", "Center", "Middle Right", "Bottom Left", "Bottom Middle", "Bottom Right")
        spinnerPosition.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, positionOptions)
        spinnerPosition.setSelection(GridPosition.entries.indexOf(settings.position))

        view.findViewById<Button>(R.id.btnConfirmPrint).setOnClickListener {
            settings.copies = etCopies.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1
            settings.customRange = etRange.text.toString().trim()
            val rgPagesRow2 = view.findViewById<RadioGroup>(R.id.rgPagesRow2)
            settings.pageMode = when {
                rgPagesRow2.checkedRadioButtonId == R.id.rbPagesSelected -> {
                    if (selectedPagesSet.isEmpty()) Toast.makeText(this, "पहले नीचे पेज पर टैप करके चुनें", Toast.LENGTH_SHORT).show()
                    PageMode.SELECTED
                }
                rgPages.checkedRadioButtonId == R.id.rbPagesOdd -> PageMode.ODD
                rgPages.checkedRadioButtonId == R.id.rbPagesEven -> PageMode.EVEN
                rgPages.checkedRadioButtonId == R.id.rbPagesRange -> PageMode.RANGE
                else -> PageMode.ALL
            }
            settings.multiPageMode = when (view.findViewById<RadioGroup>(R.id.rgMultiPage).checkedRadioButtonId) {
                R.id.rbMultiple -> MultiPageMode.MULTIPLE
                R.id.rbPoster -> MultiPageMode.POSTER
                R.id.rbBooklet -> MultiPageMode.BOOKLET
                else -> MultiPageMode.SINGLE
            }
            settings.duplexMode = when (view.findViewById<RadioGroup>(R.id.rgDuplex).checkedRadioButtonId) {
                R.id.rbBothSides -> DuplexMode.BOTH_SIDES
                R.id.rbManually -> DuplexMode.MANUALLY
                else -> DuplexMode.ONE_SIDED
            }
            settings.pageScaling = when (rgScaling.checkedRadioButtonId) {
                R.id.rbActualSize -> PageScaling.ACTUAL_SIZE
                R.id.rbShrinkToFit -> PageScaling.SHRINK_TO_FIT
                R.id.rbCustomScale -> PageScaling.CUSTOM
                else -> PageScaling.SCALE_TO_FIT
            }
            settings.customScalePercent = etCustomScale.text.toString().toIntOrNull() ?: 100
            settings.orientation = if (view.findViewById<RadioGroup>(R.id.rgOrientation).checkedRadioButtonId == R.id.rbLandscape)
                Orientation.LANDSCAPE else Orientation.PORTRAIT
            settings.margin = Margin.entries[spinnerMargin.selectedItemPosition]
            settings.position = GridPosition.entries[spinnerPosition.selectedItemPosition]

            findViewById<RecyclerView>(R.id.pageRecyclerView).adapter?.notifyDataSetChanged()
            updateSummary()
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun parsePageIndices(): List<Int> {
        val total = allBitmaps.size
        return when (settings.pageMode) {
            PageMode.ALL -> (1..total).toList()
            PageMode.ODD -> (1..total).filter { it % 2 == 1 }
            PageMode.EVEN -> (1..total).filter { it % 2 == 0 }
            PageMode.SELECTED -> selectedPagesSet.ifEmpty { (1..total).toList() }.sorted()
            PageMode.RANGE -> {
                val range = settings.customRange
                if (range.isBlank()) return (1..total).toList()
                val pages = mutableSetOf<Int>()
                range.split(",").forEach { part ->
                    val trimmed = part.trim()
                    if (trimmed.contains("-")) {
                        val bounds = trimmed.split("-").map { it.trim().toIntOrNull() ?: 0 }
                        if (bounds.size == 2 && bounds[0] in 1..total && bounds[1] in bounds[0]..total) pages.addAll(bounds[0]..bounds[1])
                    } else trimmed.toIntOrNull()?.let { if (it in 1..total) pages.add(it) }
                }
                if (pages.isEmpty()) (1..total).toList() else pages.sorted()
            }
        }
    }

    private fun buildFinalBitmaps(): List<Bitmap> {
        val indices = parsePageIndices()
        val composed = indices.map { PageComposer.compose(allBitmaps[it - 1], settings) }
        val final = mutableListOf<Bitmap>()
        repeat(settings.copies) { final.addAll(composed) }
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
            else -> Toast.makeText(this, "पहले प्रिंटर चुनें", Toast.LENGTH_SHORT).show()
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
