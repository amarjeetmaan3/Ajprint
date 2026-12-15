package com.ajprint.app.printing.documents

import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class TiffStripDecoderTest {
    @Test fun decodesUncompressedStrip() {
        assertArrayEquals(byteArrayOf(1, 2, 3), TiffStripDecoder.decode(1, byteArrayOf(1, 2, 3, 4), 3))
    }

    @Test fun decodesPackBitsLiteralAndRepeatRuns() {
        val encoded = byteArrayOf(1, 'A'.code.toByte(), 'B'.code.toByte(), 0xFF.toByte(), 'C'.code.toByte(), 0, 'D'.code.toByte())
        assertArrayEquals("ABCCD".toByteArray(), TiffStripDecoder.decode(32773, encoded, 5))
    }

    @Test fun ignoresPackBitsNoOp() {
        val encoded = byteArrayOf(0x80.toByte(), 0, 7)
        assertArrayEquals(byteArrayOf(7), TiffStripDecoder.decode(32773, encoded, 1))
    }

    @Test(expected = UnsupportedPrintFormatException::class)
    fun rejectsTruncatedPackBitsLiteral() {
        TiffStripDecoder.decode(32773, byteArrayOf(2, 1), 3)
    }

    @Test(expected = UnsupportedPrintFormatException::class)
    fun rejectsPackBitsOutputOverrun() {
        TiffStripDecoder.decode(32773, byteArrayOf(0xFE.toByte(), 9), 2)
    }

    @Test(expected = UnsupportedPrintFormatException::class)
    fun rejectsUnknownCompression() {
        TiffStripDecoder.decode(5, byteArrayOf(1), 1)
    }
}
