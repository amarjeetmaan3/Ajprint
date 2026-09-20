package com.ajprint.app.printing

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log

class UsbOtgPrintEngine(private val context: Context) {

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ACTION_USB_PERMISSION = "com.ajprint.app.USB_PERMISSION"

    fun autoDetectPrinter(): UsbDevice? {
        val deviceList = usbManager.deviceList
        for (device in deviceList.values) {
            val interfaceCount = device.interfaceCount
            for (i in 0 until interfaceCount) {
                val usbInterface = device.getInterface(i)
                // Class 7 is standard for Printers
                if (usbInterface.interfaceClass == UsbConstants.USB_CLASS_PRINTER) {
                    Log.d("AJ_PRINT", "Printer Detected: ${device.productName}")
                    return device
                }
            }
        }
        return null
    }

    fun requestPermissionAndConnect(device: UsbDevice) {
        if (!usbManager.hasPermission(device)) {
            val permissionIntent = PendingIntent.getBroadcast(
                context, 0, Intent(ACTION_USB_PERMISSION),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            usbManager.requestPermission(device, permissionIntent)
        }
    }

    // Sends RAW ESC/POS or PCL Bytes to the printer over OTG
    fun sendRawData(device: UsbDevice, data: ByteArray): Boolean {
        val usbInterface = device.getInterface(0)
        val endpoint = usbInterface.getEndpoint(0) 

        val connection = usbManager.openDevice(device) ?: return false
        
        var isSuccess = false
        if (connection.claimInterface(usbInterface, true)) {
            val bytesTransferred = connection.bulkTransfer(endpoint, data, data.size, 10000)
            isSuccess = bytesTransferred > 0
            
            connection.releaseInterface(usbInterface)
            connection.close()
        }
        return isSuccess
    }
}
