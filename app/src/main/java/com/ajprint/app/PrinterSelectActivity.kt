package com.ajprint.app

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.ajprint.app.printing.DiscoveredPrinter
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine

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
                    it.printer.host == option.printer.host && it.printer.port == option.printer.port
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

    private fun returnSelection(option: PrinterOption) {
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
