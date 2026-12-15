package com.ajprint.app

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.ajprint.app.printing.DiscoveredPrinter
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine
import com.ajprint.app.printing.PrinterTransport
import com.ajprint.app.utils.IppClient

sealed class PrinterOption(val displayName: String) {
    object Usb : PrinterOption("🔌 USB प्रिंटर (कनेक्टेड)")
    data class Wifi(val printer: DiscoveredPrinter) :
        PrinterOption("📶 ${printer.displayName()}")
    data class Bluetooth(val device: BluetoothDevice) :
        PrinterOption("🟦 Bluetooth ${device.name ?: "Printer"} (${device.address})")
}

class PrinterSelectActivity : BaseActivity() {
    private val options = mutableListOf<PrinterOption>()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var wifiEngine: WifiPrintEngine

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) addPairedBluetoothPrinters()
        else Toast.makeText(this, "Bluetooth प्रिंटर देखने के लिए अनुमति चाहिए", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_printer_select)
        wifiEngine = WifiPrintEngine(this)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        findViewById<ListView>(R.id.printerListView).adapter = adapter
        findViewById<ListView>(R.id.printerListView).setOnItemClickListener { _, _, position, _ ->
            returnSelection(options[position])
        }
        findViewById<Button>(R.id.btnRescan).setOnClickListener { startScan() }
        findViewById<Button>(R.id.btnAddNetworkPrinter).setOnClickListener { showAddNetworkPrinterDialog() }
        startScan()
    }

    private fun startScan() {
        options.clear()
        adapter.clear()
        findViewById<ProgressBar>(R.id.scanProgress).visibility = View.VISIBLE
        findViewById<TextView>(R.id.tvStatus).text = "USB, Wi-Fi और paired Bluetooth प्रिंटर खोजे जा रहे हैं..."
        if (UsbOtgPrintEngine(this).findPrinterDevice() != null) addOption(PrinterOption.Usb)
        addPairedBluetoothPrinters()

        wifiEngine.discoverPrinters(
            onFound = { printer -> runOnUiThread { addOption(PrinterOption.Wifi(printer)) } },
            onError = { err -> runOnUiThread {
                findViewById<TextView>(R.id.tvStatus).text = "स्कैन एरर: $err"
            } }
        )
        findViewById<ListView>(R.id.printerListView).postDelayed({
            wifiEngine.stopDiscovery()
            findViewById<ProgressBar>(R.id.scanProgress).visibility = View.GONE
            findViewById<TextView>(R.id.tvStatus).text =
                if (options.isEmpty()) "कोई प्रिंटर नहीं मिला" else "${options.size} प्रिंटर मिले"
        }, 9000)
    }

    private fun addPairedBluetoothPrinters() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        try {
            val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
            val bluetoothAdapter = manager.adapter
            if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) return
            bluetoothAdapter.bondedDevices.orEmpty().forEach { device ->
                addOption(PrinterOption.Bluetooth(device))
            }
        } catch (e: SecurityException) {
            Toast.makeText(this, "Bluetooth अनुमति नहीं मिली", Toast.LENGTH_SHORT).show()
        }
    }

    private fun addOption(option: PrinterOption) {
        val existingIndex = options.indexOfFirst {
            when {
                it is PrinterOption.Wifi && option is PrinterOption.Wifi ->
                    it.printer.host == option.printer.host &&
                        it.printer.port == option.printer.port &&
                        it.printer.transport == option.printer.transport
                it is PrinterOption.Bluetooth && option is PrinterOption.Bluetooth ->
                    it.device.address == option.device.address
                else -> it.displayName == option.displayName
            }
        }
        if (existingIndex >= 0) {
            options[existingIndex] = option
            adapter.remove(adapter.getItem(existingIndex))
            adapter.insert(option.displayName, existingIndex)
            return
        }
        options.add(option)
        adapter.add(option.displayName)
    }

    private fun showAddNetworkPrinterDialog() {
        val hostInput = EditText(this).apply {
            hint = "Printer IP or hostname"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        val protocolSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@PrinterSelectActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "RAW / JetDirect (port 9100)",
                    "IPP / AirPrint / Mopria (port 631)",
                    "IPPS / Secure IPP (port 631)",
                    "LPD / Network queue (port 515)"
                )
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding / 2, padding, 0)
            addView(hostInput)
            addView(protocolSpinner)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Network printer जोड़ें")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("जोड़ें", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val host = hostInput.text.toString().trim()
                if (host.isBlank() || host.contains(" ")) {
                    hostInput.error = "IP address या hostname दर्ज करें"
                    return@setOnClickListener
                }
                val (transport, port, resource) = when (protocolSpinner.selectedItemPosition) {
                    1 -> Triple(PrinterTransport.IPP, 631, "/ipp/print")
                    2 -> Triple(PrinterTransport.IPPS, 631, "/ipp/print")
                    3 -> Triple(PrinterTransport.LPD, 515, "lp")
                    else -> Triple(PrinterTransport.RAW_PDL, 9100, "/ipp/print")
                }
                val fallback = DiscoveredPrinter(host, host, port, transport, resource = resource)
                if (transport == PrinterTransport.IPP || transport == PrinterTransport.IPPS) {
                    IppClient.queryPrinterAttributesAsync(
                        host, port, resource, secure = transport == PrinterTransport.IPPS
                    ) { result ->
                        runOnUiThread {
                            val printer = result.capabilities?.let { caps ->
                                fallback.copy(
                                    name = caps.printerName?.takeIf { it.isNotBlank() } ?: host,
                                    capabilities = caps
                                )
                            } ?: fallback
                            addOption(PrinterOption.Wifi(printer))
                            if (result.capabilities == null) {
                                Toast.makeText(
                                    this,
                                    "प्रिंटर जोड़ा गया; क्षमता नहीं पढ़ पाए: ${result.error ?: "Unknown error"}",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                Toast.makeText(this, "प्रिंटर और क्षमताएँ पढ़ ली गईं", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                } else {
                    addOption(PrinterOption.Wifi(fallback))
                }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun returnSelection(option: PrinterOption) {
        if (option is PrinterOption.Wifi &&
            (option.printer.transport == PrinterTransport.RAW_PDL || option.printer.transport == PrinterTransport.LPD) &&
            option.printer.pdlLanguage.isNullOrBlank()
        ) {
            val languages = arrayOf("PCL 5", "ESC/POS", "ZPL II", "EPL / EPL2", "TSPL / TSPL2", "CPCL", "Epson ESC/P", "IBM ProPrinter", "HP-GL/2")
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@PrinterSelectActivity, android.R.layout.simple_spinner_dropdown_item, languages)
            }
            AlertDialog.Builder(this)
                .setTitle("Printer Language चुनें")
                .setMessage("RAW/LPD प्रिंटर को सही format भेजने के लिए उसकी वास्तविक command language चुनें। गलत विकल्प से प्रिंट नहीं होगा या गलत आउटपुट आ सकता है।")
                .setView(spinner)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue") { _, _ ->
                    val selected = when (spinner.selectedItemPosition) {
                        0 -> "PCL5"
                        1 -> "ESC/POS"
                        2 -> "ZPL II"
                        3 -> "EPL2"
                        4 -> "TSPL2"
                        5 -> "CPCL"
                        6 -> "ESC/P"
                        7 -> "IBM ProPrinter"
                        else -> "HP-GL/2"
                    }
                    returnSelection(PrinterOption.Wifi(option.printer.copy(pdlLanguage = selected)))
                }
                .show()
            return
        }
        val resultIntent = Intent()
        when (option) {
            is PrinterOption.Usb -> resultIntent.putExtra("PRINTER_TYPE", "USB")
            is PrinterOption.Wifi -> {
                resultIntent.putExtra("PRINTER_TYPE", "WIFI")
                resultIntent.putExtra("PRINTER_IP", option.printer.host)
                resultIntent.putExtra("PRINTER_PORT", option.printer.port)
                resultIntent.putExtra("PRINTER_NAME", option.printer.name)
                resultIntent.putExtra("PRINTER_TRANSPORT", option.printer.transport.name)
                resultIntent.putExtra("PRINTER_RESOURCE", option.printer.resource)
                resultIntent.putExtra("PRINTER_PDL_LANGUAGE", option.printer.pdlLanguage)
                resultIntent.putExtra("PRINTER_MODEL", option.printer.capabilities?.makeAndModel)
                resultIntent.putExtra("PRINTER_COLOR_SUPPORTED", option.printer.capabilities?.colorSupported ?: false)
                resultIntent.putExtra("PRINTER_DUPLEX_SUPPORTED", option.printer.capabilities?.duplexSupported ?: false)
            }
            is PrinterOption.Bluetooth -> {
                resultIntent.putExtra("PRINTER_TYPE", "BLUETOOTH")
                resultIntent.putExtra("PRINTER_BT_ADDRESS", option.device.address)
                resultIntent.putExtra("PRINTER_NAME", option.device.name ?: "Bluetooth Printer")
            }
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    override fun onDestroy() {
        if (::wifiEngine.isInitialized) wifiEngine.stopDiscovery()
        super.onDestroy()
    }
}
