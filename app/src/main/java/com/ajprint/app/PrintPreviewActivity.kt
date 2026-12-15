package com.ajprint.app

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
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
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ajprint.app.printing.*
import com.ajprint.app.printing.documents.TiffDocumentSource
import com.ajprint.app.utils.LocaleHelper
import com.ajprint.app.utils.PageComposer
import com.ajprint.app.utils.PdfRenderHelper
import com.ajprint.app.utils.PendingBitmapHolder
import com.ajprint.app.utils.PrinterPrefs
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

class PrintPreviewActivity : BaseActivity() {

    private var allBitmaps: List<Bitmap> = emptyList()
    private var originalPdfBytes: ByteArray? = null
    private var settings = PrintJobSettings()
    private val selectedPagesSet = mutableSetOf<Int>()

    private var pendingBitmaps: List<Bitmap>? = null
    private var pendingUsbDevice: UsbDevice? = null
    private var pendingUsbSettings: PrintJobSettings? = null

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
                    data.getIntExtra("PRINTER_PORT", 9100),
                    data.getStringExtra("PRINTER_TRANSPORT") ?: "AUTO",
                    data.getStringExtra("PRINTER_RESOURCE") ?: "/ipp/print",
                    data.getStringExtra("PRINTER_PDL_LANGUAGE")
                )
                "BLUETOOTH" -> PrinterPrefs.saveBluetoothPrinter(
                    this,
                    data.getStringExtra("PRINTER_NAME") ?: "Bluetooth Printer",
                    data.getStringExtra("PRINTER_BT_ADDRESS") ?: ""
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
                    .printBitmaps(device, bitmaps, pendingUsbSettings ?: settings) { success, error -> showResult(success, error) }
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
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettingsDialog() }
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

        val isTiff = mimeType.contains("tiff", ignoreCase = true) ||
            uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase() in setOf("tif", "tiff")
        if (isTiff) {
            allBitmaps = decodeTiffForPrint(uri)
        } else if (mimeType.startsWith("image/")) {
            decodeImageForPrint(uri)?.let { allBitmaps = listOf(it) }
        } else {
            if (mimeType.equals("application/pdf", ignoreCase = true)) {
                originalPdfBytes = readOriginalPdfBytes(uri)
            }
            allBitmaps = contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderHelper(this).renderPdfToBitmaps(pfd)
            } ?: emptyList()
        }
    }

    /** Decode TIFF pages through the bounded multi-page TIFF reader. */
    private fun decodeTiffForPrint(uri: Uri): List<Bitmap> {
        val input = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("TIFF file could not be opened")
        val source = input.use { TiffDocumentSource.open(it) }
        return try {
            val target = com.ajprint.app.printing.core.RenderTarget(
                settings.targetDpi, settings.targetDpi,
                if (settings.isColor) com.ajprint.app.printing.core.PrintColorMode.COLOR
                else com.ajprint.app.printing.core.PrintColorMode.GRAYSCALE
            )
            (0 until source.pageCount).map { pageIndex -> source.renderPage(pageIndex, target) }
        } finally {
            source.close()
        }
    }

    private fun readOriginalPdfBytes(uri: Uri): ByteArray? {
        val output = java.io.ByteArrayOutputStream()
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > 64 * 1024 * 1024) return null
                    output.write(buffer, 0, count)
                }
            } ?: return null
            output.toByteArray().takeIf { it.size >= 8 && it.copyOfRange(0, 5).toString(Charsets.US_ASCII) == "%PDF-" }
        } catch (_: Exception) { null }
    }

    private fun canSendOriginalPdfUnchanged(): Boolean = originalPdfBytes != null &&
        settings.isColor && settings.copies == 1 && settings.pageMode == PageMode.ALL &&
        settings.customRange.isBlank() && settings.selectedPages.isEmpty() && selectedPagesSet.isEmpty() && !settings.reverseOrder &&
        settings.multiPageMode == MultiPageMode.SINGLE && settings.duplexMode == DuplexMode.ONE_SIDED &&
        settings.paperSize.equals("A4", ignoreCase = true) && settings.pageScaling == PageScaling.SCALE_TO_FIT &&
        settings.customScalePercent == 100 && settings.orientation == Orientation.AUTO &&
        settings.margin == Margin.NORMAL && settings.position == GridPosition.CENTER

    /** Bounds large image decoding and flattens transparent pixels onto white for printers. */
    private fun decodeImageForPrint(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val maxPixels = 16_000_000L
        var sampleSize = 1
        while ((bounds.outWidth.toLong() / sampleSize) *
            (bounds.outHeight.toLong() / sampleSize) > maxPixels
        ) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        return try {
            val normalized = com.ajprint.app.utils.UniversalRasterEncoder.normalizeForPrint(decoded)
            if (normalized !== decoded && !decoded.isRecycled) decoded.recycle()
            val orientation = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            }
            if (matrix.isIdentity) normalized else Bitmap.createBitmap(
                normalized, 0, 0, normalized.width, normalized.height, matrix, true
            ).also { if (it !== normalized && !normalized.isRecycled) normalized.recycle() }
        } catch (e: Exception) {
            if (!decoded.isRecycled) decoded.recycle()
            throw e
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
            "${settings.paperSize} | ${orientationLabel(settings.orientation)} | ${if (settings.isColor) "Color" else "B&W"}"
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

  private fun openSettingsDialog() {
        val dialog = android.app.Dialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_settings, null)
        dialog.setContentView(view)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.85).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val flipper = view.findViewById<android.widget.ViewFlipper>(R.id.flipper)
        val switchColorMode = view.findViewById<Switch>(R.id.switchColorMode)
        switchColorMode.isChecked = settings.isColor
        switchColorMode.setOnCheckedChangeListener { _, checked -> settings.isColor = checked }

        val etCopies = view.findViewById<EditText>(R.id.etCopies)
        val rgPages = view.findViewById<RadioGroup>(R.id.rgPages)
        val etRange = view.findViewById<EditText>(R.id.etPageRange)
        val rgMultiPage = view.findViewById<RadioGroup>(R.id.rgMultiPage)
        val rgDuplex = view.findViewById<RadioGroup>(R.id.rgDuplex)
        val rgScaling = view.findViewById<RadioGroup>(R.id.rgScaling)
        val etCustomScale = view.findViewById<EditText>(R.id.etCustomScale)
        val rgOrientation = view.findViewById<RadioGroup>(R.id.rgOrientation)
        val spinnerMargin = view.findViewById<Spinner>(R.id.spinnerMargin)
        val spinnerPosition = view.findViewById<Spinner>(R.id.spinnerPosition)
        val spinnerPaperSize = view.findViewById<Spinner>(R.id.spinnerPaperSize)
        val paperOptions = listOf("A4", "Letter", "Legal", "4x6", "58mm", "80mm")
        spinnerPaperSize.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, paperOptions)
        spinnerPaperSize.setSelection(paperOptions.indexOfFirst { it.equals(settings.paperSize, true) }.coerceAtLeast(0))

        // मौजूदा settings से फॉर्म भरना
        etCopies.setText(settings.copies.toString())
        etRange.setText(settings.customRange)
        etRange.isEnabled = settings.pageMode == PageMode.RANGE
        when (settings.pageMode) {
            PageMode.ODD -> rgPages.check(R.id.rbPagesOdd)
            PageMode.EVEN -> rgPages.check(R.id.rbPagesEven)
            PageMode.RANGE -> rgPages.check(R.id.rbPagesRange)
            PageMode.SELECTED -> rgPages.check(R.id.rbPagesSelected)
            else -> rgPages.check(R.id.rbPagesAll)
        }
        rgPages.setOnCheckedChangeListener { _, id -> etRange.isEnabled = id == R.id.rbPagesRange }

        when (settings.multiPageMode) {
            MultiPageMode.MULTIPLE -> rgMultiPage.check(R.id.rbMultiple)
            MultiPageMode.POSTER -> rgMultiPage.check(R.id.rbPoster)
            MultiPageMode.BOOKLET -> rgMultiPage.check(R.id.rbBooklet)
            else -> rgMultiPage.check(R.id.rbSingle)
        }
        when (settings.duplexMode) {
            DuplexMode.BOTH_SIDES -> rgDuplex.check(R.id.rbBothSides)
            DuplexMode.MANUALLY -> rgDuplex.check(R.id.rbManually)
            else -> rgDuplex.check(R.id.rbOneSide)
        }

        etCustomScale.setText(settings.customScalePercent.toString())
        etCustomScale.isEnabled = settings.pageScaling == PageScaling.CUSTOM
        when (settings.pageScaling) {
            PageScaling.ACTUAL_SIZE -> rgScaling.check(R.id.rbActualSize)
            PageScaling.SHRINK_TO_FIT -> rgScaling.check(R.id.rbShrinkToFit)
            PageScaling.CUSTOM -> rgScaling.check(R.id.rbCustomScale)
            else -> rgScaling.check(R.id.rbScaleToFit)
        }
        rgScaling.setOnCheckedChangeListener { _, id -> etCustomScale.isEnabled = id == R.id.rbCustomScale }
        rgOrientation.check(if (settings.orientation == Orientation.LANDSCAPE) R.id.rbLandscape else R.id.rbPortrait)

        val marginOptions = listOf("No Margin", "By Printable Area", "Narrow", "Normal", "Wide")
        spinnerMargin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, marginOptions)
        spinnerMargin.setSelection(Margin.entries.indexOf(settings.margin))

        val positionOptions = listOf("Top Left", "Top Middle", "Top Right", "Middle Left", "Center", "Middle Right", "Bottom Left", "Bottom Middle", "Bottom Right")
        spinnerPosition.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, positionOptions)
        spinnerPosition.setSelection(GridPosition.entries.indexOf(settings.position))

        fun refreshRootLabels() {
            view.findViewById<TextView>(R.id.valCopies).text = settings.copies.toString()
            view.findViewById<TextView>(R.id.valPages).text = pageModeLabel(settings.pageMode, settings.customRange)
            view.findViewById<TextView>(R.id.valMultiPage).text = settings.multiPageMode.name.lowercase().replaceFirstChar { it.uppercase() }
            view.findViewById<TextView>(R.id.valDuplex).text = when (settings.duplexMode) {
                DuplexMode.BOTH_SIDES -> "Both sides"; DuplexMode.MANUALLY -> "Manually"; else -> "One side only"
            }
            view.findViewById<TextView>(R.id.valSizeLayout).text = "${scalingLabel(settings.pageScaling)} | ${marginLabel(settings.margin)}"
        }
        refreshRootLabels()

        // Root रो क्लिक → संबंधित चाइल्ड खोलना
        view.findViewById<LinearLayout>(R.id.rowCopies).setOnClickListener { flipper.displayedChild = 1 }
        view.findViewById<LinearLayout>(R.id.rowPages).setOnClickListener { flipper.displayedChild = 2 }
        view.findViewById<LinearLayout>(R.id.rowMultiPage).setOnClickListener { flipper.displayedChild = 3 }
        view.findViewById<LinearLayout>(R.id.rowDuplex).setOnClickListener { flipper.displayedChild = 4 }
        view.findViewById<LinearLayout>(R.id.rowSizeLayout).setOnClickListener { flipper.displayedChild = 5 }

        // हर चाइल्ड का Back → root पर वापस
        view.findViewById<Button>(R.id.btnCopiesBack).setOnClickListener { flipper.displayedChild = 0 }
        view.findViewById<Button>(R.id.btnPagesBack).setOnClickListener { flipper.displayedChild = 0 }
        view.findViewById<Button>(R.id.btnMultiPageBack).setOnClickListener { flipper.displayedChild = 0 }
        view.findViewById<Button>(R.id.btnDuplexBack).setOnClickListener { flipper.displayedChild = 0 }
        view.findViewById<Button>(R.id.btnSizeLayoutBack).setOnClickListener { flipper.displayedChild = 0 }

        // हर चाइल्ड का OK → settings में सेव, root पर वापस, लेबल रिफ्रेश
        view.findViewById<Button>(R.id.btnCopiesOk).setOnClickListener {
            settings.copies = etCopies.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1
            refreshRootLabels(); flipper.displayedChild = 0
        }
        view.findViewById<Button>(R.id.btnPagesOk).setOnClickListener {
            settings.customRange = etRange.text.toString().trim()
            settings.pageMode = when (rgPages.checkedRadioButtonId) {
                R.id.rbPagesOdd -> PageMode.ODD
                R.id.rbPagesEven -> PageMode.EVEN
                R.id.rbPagesRange -> PageMode.RANGE
                R.id.rbPagesSelected -> {
                    if (selectedPagesSet.isEmpty()) Toast.makeText(this, "नीचे पेज पर टैप करके चुनें", Toast.LENGTH_SHORT).show()
                    PageMode.SELECTED
                }
                else -> PageMode.ALL
            }
            findViewById<RecyclerView>(R.id.pageRecyclerView).adapter?.notifyDataSetChanged()
            refreshRootLabels(); flipper.displayedChild = 0
        }
        view.findViewById<Button>(R.id.btnMultiPageOk).setOnClickListener {
            settings.multiPageMode = when (rgMultiPage.checkedRadioButtonId) {
                R.id.rbMultiple -> MultiPageMode.MULTIPLE
                R.id.rbPoster -> MultiPageMode.POSTER
                R.id.rbBooklet -> MultiPageMode.BOOKLET
                else -> MultiPageMode.SINGLE
            }
            refreshRootLabels(); flipper.displayedChild = 0
        }
        view.findViewById<Button>(R.id.btnDuplexOk).setOnClickListener {
            settings.duplexMode = when (rgDuplex.checkedRadioButtonId) {
                R.id.rbBothSides -> DuplexMode.BOTH_SIDES
                R.id.rbManually -> DuplexMode.MANUALLY
                else -> DuplexMode.ONE_SIDED
            }
            refreshRootLabels(); flipper.displayedChild = 0
        }
        view.findViewById<Button>(R.id.btnSizeLayoutOk).setOnClickListener {
            settings.pageScaling = when (rgScaling.checkedRadioButtonId) {
                R.id.rbActualSize -> PageScaling.ACTUAL_SIZE
                R.id.rbShrinkToFit -> PageScaling.SHRINK_TO_FIT
                R.id.rbCustomScale -> PageScaling.CUSTOM
                else -> PageScaling.SCALE_TO_FIT
            }
            settings.customScalePercent = etCustomScale.text.toString().toIntOrNull() ?: 100
            settings.orientation = if (rgOrientation.checkedRadioButtonId == R.id.rbLandscape) Orientation.LANDSCAPE else Orientation.PORTRAIT
            settings.paperSize = paperOptions.getOrElse(spinnerPaperSize.selectedItemPosition) { "A4" }
            settings.margin = Margin.entries[spinnerMargin.selectedItemPosition]
            settings.position = GridPosition.entries[spinnerPosition.selectedItemPosition]
            findViewById<RecyclerView>(R.id.pageRecyclerView).adapter?.notifyDataSetChanged()
            refreshRootLabels(); flipper.displayedChild = 0
        }

        // Root का OK → पूरा डायलॉग बंद, मुख्य स्क्रीन की समरी अपडेट
        view.findViewById<Button>(R.id.btnRootOk).setOnClickListener {
            updateSummary()
            dialog.dismiss()
        }

        // फोन के Back बटन से भी: चाइल्ड स्क्रीन में हो तो root पर वापस, root में हो तो डायलॉग बंद
        dialog.setOnKeyListener { _, keyCode, _ ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                if (flipper.displayedChild != 0) { flipper.displayedChild = 0; true }
                else { updateSummary(); dialog.dismiss(); true }
            } else false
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
            "BLUETOOTH" -> "🟦 ${PrinterPrefs.getName(this)}"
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
                    UsbOtgPrintEngine(this).printBitmaps(device, bitmaps, settings) { success, error -> showResult(success, error) }
                } else {
                    pendingUsbDevice = device
                    pendingBitmaps = bitmaps
                    pendingUsbSettings = settings.copy()
                    UsbOtgPrintEngine(this).requestPermissionAndPrint(device, bitmaps, settings) { _, _ -> }
                }
            }
            "WIFI" -> {
                val ip = PrinterPrefs.getIp(this)
                val port = PrinterPrefs.getPort(this)
                if (ip.isNullOrEmpty()) {
                    Toast.makeText(this, "WiFi प्रिंटर की जानकारी नहीं मिली", Toast.LENGTH_SHORT).show()
                    return
                }
                val transport = runCatching {
                    PrinterTransport.valueOf(PrinterPrefs.getTransport(this))
                }.getOrNull() ?: when (port) {
                    631 -> PrinterTransport.IPP
                    515 -> PrinterTransport.LPD
                    else -> PrinterTransport.RAW_PDL
                }
                WifiPrintEngine(this).printBitmaps(
                    bitmaps, ip, port, transport, PrinterPrefs.getResource(this), settings.isColor, settings,
                    if (canSendOriginalPdfUnchanged()) originalPdfBytes else null,
                    rawPdlLanguage = PrinterPrefs.getPdlLanguage(this)
                ) { success, error -> showResult(success, error) }
            }
            "BLUETOOTH" -> {
                val address = PrinterPrefs.getBluetoothAddress(this)
                if (address.isNullOrBlank()) {
                    Toast.makeText(this, "Bluetooth प्रिंटर की जानकारी नहीं मिली", Toast.LENGTH_SHORT).show()
                    return
                }
                try {
                    val device = BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(address)
                    if (device == null) {
                        Toast.makeText(this, "Bluetooth उपलब्ध नहीं है", Toast.LENGTH_SHORT).show()
                        return
                    }
                    BluetoothPrintEngine(this).printBitmaps(device, bitmaps, settings) { success, error -> showResult(success, error) }
                } catch (e: SecurityException) {
                    Toast.makeText(this, "Bluetooth अनुमति नहीं मिली; प्रिंटर दोबारा चुनें", Toast.LENGTH_LONG).show()
                } catch (e: IllegalArgumentException) {
                    Toast.makeText(this, "Bluetooth प्रिंटर का पता अमान्य है", Toast.LENGTH_LONG).show()
                }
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
