package com.ajprint.app.utils

import android.content.Context

/** आखिरी इस्तेमाल किया गया प्रिंटर याद रखने के लिए — जैसे NokoPrint करता है */
object PrinterPrefs {
    private const val PREFS = "ajprint_printer_prefs"

    fun saveWifiPrinter(context: Context, name: String, ip: String, port: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("type", "WIFI")
            .putString("name", name)
            .putString("ip", ip)
            .putInt("port", port)
            .apply()
    }

    fun saveUsbPrinter(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("type", "USB")
            .apply()
    }

    fun getType(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("type", null)

    fun getName(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("name", null)

    fun getIp(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("ip", null)

    fun getPort(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("port", 9100)

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
