package com.ajprint.app.utils

/**
 * यह फाइल थर्मल/रसीद प्रिंटर्स (Thermal Printers) की सीक्रेट भाषा (ESC/POS) है।
 * जब आप OTG केबल से थर्मल प्रिंटर जोड़ेंगे, तो यह क्लास कमांड्स भेजेगी।
 */
object EscPosHelper {

    // 1. प्रिंटर को रिसेट और तैयार करने का कमांड
    fun initPrinter(): ByteArray {
        return byteArrayOf(0x1B, 0x40)
    }

    // 2. नॉर्मल टेक्स्ट प्रिंट करने का कमांड (Newline के साथ)
    fun printText(text: String): ByteArray {
        return text.toByteArray(Charsets.UTF_8) + byteArrayOf(0x0A)
    }

    // 3. पेपर को ऑटोमैटिक काटने का कमांड (Auto-Cutter)
    fun cutPaper(): ByteArray {
        return byteArrayOf(0x1D, 0x56, 0x41, 0x10)
    }

    // 4. कैश ड्रॉर (गल्ला) खोलने का कमांड (दुकानों के लिए)
    fun openCashDrawer(): ByteArray {
        return byteArrayOf(0x1B, 0x70, 0x00, 0x19, 0xFA.toByte())
    }

    // 5. टेक्स्ट को बीच में (Center) अलाइन करने का कमांड
    fun alignCenter(): ByteArray {
        return byteArrayOf(0x1B, 0x61, 0x01)
    }

    // 6. टेक्स्ट को लेफ्ट (Left) अलाइन करने का कमांड
    fun alignLeft(): ByteArray {
        return byteArrayOf(0x1B, 0x61, 0x00)
    }
}
