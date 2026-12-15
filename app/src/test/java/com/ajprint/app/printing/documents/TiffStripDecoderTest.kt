package com.ajprint.app.printing.documents

import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

class TiffStripDecoderTest {
    @Test fun decodesUncompressedStrip() {
        assertArrayEquals(byteArrayOf(1, 2, 3), TiffStripDecoder.decode(1, byteArrayOf(1, 2, 3, 4), 3))
    }

    @Test fun reversesHorizontalPredictorForGrayscaleRows() {
        val data = byteArrayOf(10, 10, 10, 2, 3, 4)
        TiffStripDecoder.applyHorizontalPredictor(data, rowBytes = 3, rows = 2, samplesPerPixel = 1)
        assertArrayEquals(byteArrayOf(10, 20, 30, 2, 5, 9), data)
    }

    @Test fun reversesHorizontalPredictorForRgbPixels() {
        val data = byteArrayOf(10, 20, 30, 1, 2, 3)
        TiffStripDecoder.applyHorizontalPredictor(data, rowBytes = 6, rows = 1, samplesPerPixel = 3)
        assertArrayEquals(byteArrayOf(10, 20, 30, 11, 22, 33), data)
    }


    @Test fun decodesZlibWrappedTiffDeflate() {
        val original = "TIFF Deflate data".toByteArray()
        assertArrayEquals(original, TiffStripDecoder.decode(8, deflate(original, nowrap = false), original.size))
    }

    @Test fun decodesRawLegacyTiffDeflate() {
        val original = "legacy TIFF Deflate".toByteArray()
        assertArrayEquals(original, TiffStripDecoder.decode(32946, deflate(original, nowrap = true), original.size))
    }

    private fun deflate(input: ByteArray, nowrap: Boolean): ByteArray {
        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output, Deflater(Deflater.DEFAULT_COMPRESSION, nowrap)).use { it.write(input) }
        return output.toByteArray()
    }

    @Test fun decodesPackBitsLiteralAndRepeatRuns() {
        val encoded = byteArrayOf(1, 'A'.code.toByte(), 'B'.code.toByte(), 0xFF.toByte(), 'C'.code.toByte(), 0, 'D'.code.toByte())
        assertArrayEquals("ABCCD".toByteArray(), TiffStripDecoder.decode(32773, encoded, 5))
    }

    @Test fun decodesTiffLzwLiteralCodes() {
        val encoded = pack9(256, 65, 66, 257)
        assertArrayEquals("AB".toByteArray(), TiffStripDecoder.decode(5, encoded, 2))
    }

    @Test fun handlesTiffLzwNineToTenBitWidthTransition() {
        val codes = (0..255).toList()
        val widths = codes.indices.map { if (it <= 253) 9 else 10 } + 10
        val encoded = packVariable(codes + 257, widths)
        assertArrayEquals(ByteArray(256) { it.toByte() }, TiffStripDecoder.decode(5, encoded, 256))
    }

    @Test fun decodesTiffLzwKwKwKCase() {
        val encoded = pack9(256, 65, 258, 257)
        assertArrayEquals("AAA".toByteArray(), TiffStripDecoder.decode(5, encoded, 3))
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

    private fun packVariable(codes: List<Int>, widths: List<Int>): ByteArray {
        val bits = StringBuilder()
        codes.forEachIndexed { index, code -> bits.append(code.toString(2).padStart(widths[index], '0')) }
        while (bits.length % 8 != 0) bits.append('0')
        return ByteArray(bits.length / 8) { index ->
            bits.substring(index * 8, index * 8 + 8).toInt(2).toByte()
        }
    }

    private fun pack9(vararg codes: Int): ByteArray {
        val bits = StringBuilder()
        codes.forEach { code -> bits.append(code.toString(2).padStart(9, '0')) }
        while (bits.length % 8 != 0) bits.append('0')
        return ByteArray(bits.length / 8) { index ->
            bits.substring(index * 8, index * 8 + 8).toInt(2).toByte()
        }
    }

    @Test(expected = UnsupportedPrintFormatException::class)
    fun rejectsUnknownCompression() {
        TiffStripDecoder.decode(5, byteArrayOf(1), 1)
    }
}
