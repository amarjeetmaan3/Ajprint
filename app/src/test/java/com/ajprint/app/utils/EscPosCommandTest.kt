package com.ajprint.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EscPosCommandTest {
    @Test fun codeTableSelectionUsesExplicitEscTCommand() {
        assertEquals(listOf(0x1B, 0x74, 17), EscPosHelper.selectCharacterCodeTable(17).map { it.toInt() and 0xFF })
    }

    @Test fun barcodeUsesCode128SubsetBAndDeclaredLength() {
        val bytes = EscPosHelper.code128Barcode("AJ123")
        assertTrue(bytes.take(12).map { it.toInt() and 0xFF } ==
            listOf(0x1D,0x68,80,0x1D,0x77,2,0x1D,0x48,2,0x1D,0x6B,73))
        assertEquals(7, bytes[12].toInt() and 0xFF)
        assertEquals("{BAJ123", String(bytes.copyOfRange(13, bytes.size), Charsets.US_ASCII))
    }

    @Test fun qrCommandStoresUtf8PayloadAndPrintsSymbol() {
        val bytes = EscPosHelper.qrCode("नमस्ते")
        val payload = "नमस्ते".toByteArray(Charsets.UTF_8)
        val storeHeader = byteArrayOf(0x1D,0x28,0x6B,(payload.size+3).toByte(),0x00,0x31,0x50,0x30)
        assertTrue(bytes.toList().windowed(storeHeader.size).any { it == storeHeader.toList() })
        assertTrue(bytes.takeLast(8).map { it.toInt() and 0xFF } ==
            listOf(0x1D,0x28,0x6B,0x03,0x00,0x31,0x51,0x30))
    }

    @Test fun pcl5PackBitsCompressesRunsAndPreservesLiteralBytes() {
        val encoded = UniversalRasterEncoder.encodePcl5PackBits(byteArrayOf(1, 1, 1, 2, 3, 4, 5))
        assertEquals(listOf(0xFE, 1, 0x03, 2, 3, 4, 5), encoded.map { it.toInt() and 0xFF })
    }

    @Test fun pcl5PackBitsSplitsLongRunsAtPacketLimit() {
        val encoded = UniversalRasterEncoder.encodePcl5PackBits(ByteArray(130) { 7 })
        assertEquals(listOf(0x81, 7, 0xFF, 7), encoded.map { it.toInt() and 0xFF })
    }

    @Test fun invalidBarcodeAndQrInputsAreRejected() {
        try { EscPosHelper.code128Barcode("हिंदी"); throw AssertionError("Expected validation failure") }
        catch (_: IllegalArgumentException) {}
        try { EscPosHelper.qrCode(""); throw AssertionError("Expected validation failure") }
        catch (_: IllegalArgumentException) {}
    }
}
