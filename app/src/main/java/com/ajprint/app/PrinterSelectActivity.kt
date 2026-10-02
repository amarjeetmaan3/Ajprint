package com.ajprint.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.printing.DiscoveredPrinter
import com.ajprint.app.printing.UsbOtgPrintEngine
import com.ajprint.app.printing.WifiPrintEngine

sealed class PrinterOption(val displayName: String) {
    object Usb : PrinterOption("🔌 USB प्रिंटर (कनेक्टेड)")
    data class Wifi(val printer: DiscoveredPrinter) :
        PrinterOption("📶 ${printer.name}  (${printer.host})")
}

class PrinterSelectActivity : BaseActivity() {                                                            

    private val options = mutableListOf<PrinterOption>()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var wifiEngine: WifiPrintEngine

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
        findViewById<TextView>(R.id.tvStatus).text = "प्रिंटर खोजे जा रहे हैं..."

        // पहले USB चेक करो — तुरंत मिल जाता है
        val usbDevice = UsbOtgPrintEngine(this).findPrinterDevice()
        if (usbDevice != null) {
            addOption(PrinterOption.Usb)
        }

        // फिर WiFi डिस्कवरी शुरू करो
        wifiEngine.discoverPrinters(
            onFound = { printer -> runOnUiThread { addOption(PrinterOption.Wifi(printer)) } },
            onError = { err -> runOnUiThread { findViewById<TextView>(R.id.tvStatus).text = "स्कैन एरर: $err" } }
        )

        // 6 सेकंड बाद स्कैन बंद — WiFi डिस्कवरी को इतना समय काफी होता है
        findViewById<ListView>(R.id.printerListView).postDelayed({
            wifiEngine.stopDiscovery()
            findViewById<ProgressBar>(R.id.scanProgress).visibility = View.GONE
            findViewById<TextView>(R.id.tvStatus).text =
                if (options.isEmpty()) "कोई प्रिंटर नहीं मिला" else "${options.size} प्रिंटर मिले"
        }, 6000)
    }

    private fun addOption(option: PrinterOption) {
        if (options.any { it.displayName == option.displayName }) return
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

                // टेम्परेरी टेस्ट — प्रिंटर IPP समझता है या नहीं, टोस्ट में दिखाएगा
                com.ajprint.app.utils.IppClient.testConnection(option.printer.host) { success, info ->
                    runOnUiThread {
                        val msg = if (success) "IPP कनेक्शन ✅ $info" else "IPP फेल ❌ $info"
                        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    override fun onDestroy() {
        wifiEngine.stopDiscovery()
        super.onDestroy()
    }
}
