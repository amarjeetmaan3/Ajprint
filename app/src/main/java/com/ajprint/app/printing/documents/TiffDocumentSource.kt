package com.ajprint.app.printing.documents

import android.graphics.Bitmap
import android.graphics.Color
import com.ajprint.app.printing.core.PrintDocumentMetadata
import com.ajprint.app.printing.core.PrintDocumentSource
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Bounded baseline TIFF decoder for chunky grayscale, bilevel and RGB documents.
 * Supports uncompressed, TIFF LZW, Deflate and PackBits strips; other compression schemes are rejected
 * explicitly rather than being misread as pixels.
 */
class TiffDocumentSource private constructor(
    private val pages: List<Bitmap>,
    private val original: ByteArray
) : PrintDocumentSource {
    override val pageCount: Int get() = pages.size
    override val metadata = PrintDocumentMetadata(sourceMimeType = "image/tiff")
    override fun renderPage(pageIndex: Int, target: RenderTarget): Bitmap {
        require(pageIndex in pages.indices) { "TIFF page index is out of range" }
        val source = pages[pageIndex]
        val maxPixels = 12_000_000L
        val pixels = source.width.toLong() * source.height
        val scale = if (pixels > maxPixels) kotlin.math.sqrt(maxPixels.toDouble() / pixels).toFloat() else 1f
        return if (scale < 1f) Bitmap.createScaledBitmap(source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1), true)
        else source.copy(Bitmap.Config.ARGB_8888, false)
    }
    override fun openOriginalDocumentStream(): InputStream = ByteArrayInputStream(original)
    override fun close() { pages.forEach { if (!it.isRecycled) it.recycle() } }

    companion object {
        private const val MAX_FILE_BYTES = 64 * 1024 * 1024
        private const val MAX_PAGES = 100
        private const val MAX_PAGE_PIXELS = 12_000_000L

        fun open(input: InputStream): TiffDocumentSource {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (bytes.size() + count > MAX_FILE_BYTES) {
                    throw UnsupportedPrintFormatException("TIFF exceeds the 64 MB safety limit")
                }
                bytes.write(buffer, 0, count)
            }
            val data = bytes.toByteArray()
            val reader = TiffReader(data)
            val bitmaps = mutableListOf<Bitmap>()
            try {
                var ifd = reader.firstIfd()
                while (ifd != 0L) {
                    if (bitmaps.size >= MAX_PAGES) throw UnsupportedPrintFormatException("TIFF has more than $MAX_PAGES pages")
                    bitmaps.add(reader.decodeIfd(ifd))
                    ifd = reader.nextIfd(ifd)
                }
                if (bitmaps.isEmpty()) throw UnsupportedPrintFormatException("TIFF contains no image pages")
                return TiffDocumentSource(bitmaps, data)
            } catch (e: Exception) {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                throw e
            }
        }
    }

    private class TiffReader(private val bytes: ByteArray) {
        private val order: ByteOrder
        private val view: ByteBuffer
        init {
            if (bytes.size < 8) throw UnsupportedPrintFormatException("TIFF header is truncated")
            order = when {
                bytes[0] == 0x49.toByte() && bytes[1] == 0x49.toByte() -> ByteOrder.LITTLE_ENDIAN
                bytes[0] == 0x4D.toByte() && bytes[1] == 0x4D.toByte() -> ByteOrder.BIG_ENDIAN
                else -> throw UnsupportedPrintFormatException("Invalid TIFF byte order")
            }
            view = ByteBuffer.wrap(bytes).order(order)
            if (u16(2) != 42) throw UnsupportedPrintFormatException("BigTIFF and non-baseline TIFF are not supported")
        }
        fun firstIfd() = u32(4)
        fun nextIfd(offset: Long): Long {
            val count = u16(offset.toInt())
            return u32(offset.toInt() + 2 + count * 12)
        }
        fun decodeIfd(offset: Long): Bitmap {
            val base = offset.toInt()
            val count = u16(base)
            val tags = mutableMapOf<Int, LongArray>()
            repeat(count) { index ->
                val entry = base + 2 + index * 12
                val tag = u16(entry)
                val type = u16(entry + 2)
                val n = u32(entry + 4).toInt()
                if (n !in 1..100000) return@repeat
                val size = when (type) { 1, 2, 6, 7 -> 1; 3, 8 -> 2; 4, 9 -> 4; else -> 0 }
                if (size == 0) return@repeat
                val valueOffset = if (n * size <= 4) entry + 8 else u32(entry + 8).toInt()
                if (valueOffset < 0 || valueOffset.toLong() + n.toLong() * size > bytes.size) {
                    throw UnsupportedPrintFormatException("TIFF tag data is outside the file")
                }
                val values = LongArray(n)
                for (i in 0 until n) values[i] = when (size) {
                    1 -> bytes[valueOffset + i].toLong() and 0xFF
                    2 -> u16(valueOffset + i * 2).toLong()
                    else -> u32(valueOffset + i * 4)
                }
                tags[tag] = values
            }
            fun one(tag: Int, default: Long = 0L) = tags[tag]?.firstOrNull() ?: default
            val width = one(256).toInt()
            val height = one(257).toInt()
            if (width <= 0 || height <= 0 || width.toLong() * height > MAX_PAGE_PIXELS) {
                throw UnsupportedPrintFormatException("TIFF page dimensions exceed safe limits")
            }
            val compression = one(259, 1)
            if (compression !in setOf(1L, 5L, 8L, 32946L, 32773L)) throw UnsupportedPrintFormatException("Unsupported TIFF compression=$compression (supported: none, LZW, Deflate, PackBits)")
            val predictor = one(317, 1).toInt()
            if (predictor !in setOf(1, 2)) throw UnsupportedPrintFormatException("Unsupported TIFF predictor=$predictor")
            val samples = one(277, 1).toInt()
            val bits = tags[258] ?: longArrayOf(1)
            val bitsPerSample = bits.firstOrNull()?.toInt() ?: 1
            if (bits.any { it.toInt() != bitsPerSample } || bitsPerSample !in setOf(1, 8)) {
                throw UnsupportedPrintFormatException("TIFF supports only uniform 1-bit or 8-bit samples")
            }
            if (samples !in 1..3 || (samples == 3 && bitsPerSample != 8) || (photoIsRgb(one(262, 1).toInt()) && samples != 3)) {
                throw UnsupportedPrintFormatException("Unsupported TIFF color layout")
            }
            if (predictor == 2 && bitsPerSample != 8) {
                throw UnsupportedPrintFormatException("TIFF horizontal predictor currently requires 8-bit samples")
            }
            if (one(284, 1) != 1L) throw UnsupportedPrintFormatException("Planar TIFF samples are not supported")
            val offsets = tags[273] ?: throw UnsupportedPrintFormatException("TIFF strip offsets are missing")
            val byteCounts = tags[279] ?: throw UnsupportedPrintFormatException("TIFF strip byte counts are missing")
            if (offsets.size != byteCounts.size) throw UnsupportedPrintFormatException("TIFF strip metadata is inconsistent")
            val rowsPerStripValue = one(278, height.toLong()).toInt()
            if (rowsPerStripValue <= 0) throw UnsupportedPrintFormatException("TIFF rows-per-strip must be positive")
            val rowsPerStrip = rowsPerStripValue
            val photo = one(262, 1).toInt()
            if (photo !in 0..1 && photo != 2) throw UnsupportedPrintFormatException("Unsupported TIFF photometric interpretation")
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                var rowBase = 0
                offsets.indices.forEach { strip ->
                    val start = offsets[strip].toInt()
                    val length = byteCounts[strip].toInt()
                    if (start < 0 || length < 0 || start.toLong() + length > bytes.size) {
                        throw UnsupportedPrintFormatException("TIFF strip is outside the file")
                    }
                    val rowCount = minOf(rowsPerStrip, height - rowBase)
                    if (rowCount <= 0) throw UnsupportedPrintFormatException("TIFF contains extra strips beyond the image height")
                    val rowBytes = if (bitsPerSample == 1) (width + 7) / 8 else width * samples
                    val expectedBytes = rowBytes.toLong() * rowCount
                    if (expectedBytes > Int.MAX_VALUE) throw UnsupportedPrintFormatException("TIFF strip is too large")
                    val stripInput = bytes.copyOfRange(start, start + length)
                    val stripData = TiffStripDecoder.decode(compression.toInt(), stripInput, expectedBytes.toInt())
                    if (predictor == 2) TiffStripDecoder.applyHorizontalPredictor(stripData, rowBytes, rowCount, samples)
                    val pixels = IntArray(width * rowCount)
                    for (y in 0 until rowCount) for (x in 0 until width) {
                        val pixel = if (bitsPerSample == 1) {
                            val bit = (stripData[y * rowBytes + x / 8].toInt() ushr (7 - x % 8)) and 1
                            val v = if (photo == 0) if (bit == 0) 255 else 0 else if (bit == 1) 255 else 0
                            Color.rgb(v, v, v)
                        } else if (samples == 1) {
                            val v0 = stripData[y * rowBytes + x].toInt() and 0xFF
                            val v = if (photo == 0) 255 - v0 else v0
                            Color.rgb(v, v, v)
                        } else {
                            val p = y * rowBytes + x * 3
                            Color.rgb(stripData[p].toInt() and 0xFF, stripData[p + 1].toInt() and 0xFF, stripData[p + 2].toInt() and 0xFF)
                        }
                        pixels[y * width + x] = pixel
                    }
                    bitmap.setPixels(pixels, 0, width, 0, rowBase, width, rowCount)
                    rowBase += rowCount
                }
                if (rowBase != height) throw UnsupportedPrintFormatException("TIFF strips do not cover the complete page")
                return bitmap
            } catch (e: Exception) {
                bitmap.recycle()
                throw e
            }
        }
        private fun photoIsRgb(value: Int): Boolean = value == 2

        private fun u16(offset: Int): Int {
            if (offset < 0 || offset + 2 > bytes.size) throw UnsupportedPrintFormatException("TIFF offset is invalid")
            return view.getShort(offset).toInt() and 0xFFFF
        }
        private fun u32(offset: Int): Long {
            if (offset < 0 || offset + 4 > bytes.size) throw UnsupportedPrintFormatException("TIFF offset is invalid")
            return view.getInt(offset).toLong() and 0xFFFFFFFFL
        }
    }
}


/** TIFF strip decoder for uncompressed, LZW, Deflate and PackBits data. */
internal object TiffStripDecoder {
    /** Reverse TIFF Predictor 2 after decompression; byte arithmetic wraps modulo 256. */
    fun applyHorizontalPredictor(data: ByteArray, rowBytes: Int, rows: Int, samplesPerPixel: Int) {
        require(rowBytes >= 0 && rows >= 0 && samplesPerPixel in 1..3)
        require(data.size == rowBytes * rows)
        for (row in 0 until rows) {
            val start = row * rowBytes
            for (index in samplesPerPixel until rowBytes) {
                val current = data[start + index].toInt() and 0xFF
                val previous = data[start + index - samplesPerPixel].toInt() and 0xFF
                data[start + index] = (current + previous).toByte()
            }
        }
    }

    fun decode(compression: Int, input: ByteArray, expectedSize: Int): ByteArray {
        require(expectedSize >= 0)
        return when (compression) {
            1 -> {
                if (input.size < expectedSize) throw UnsupportedPrintFormatException("TIFF strip is truncated")
                input.copyOf(expectedSize)
            }
            5 -> decodeLzw(input, expectedSize)
            8, 32946 -> decodeDeflate(input, expectedSize)
            32773 -> decodePackBits(input, expectedSize)
            else -> throw UnsupportedPrintFormatException("Unsupported TIFF compression=$compression")
        }
    }

    /** TIFF LZW uses MSB-first 9..12-bit codes and the early width transition. */
    private fun decodeLzw(input: ByteArray, expectedSize: Int): ByteArray {
        class BitReader {
            var bitOffset = 0
            fun read(width: Int): Int? {
                if (bitOffset + width > input.size * 8) return null
                var value = 0
                repeat(width) {
                    val byteIndex = bitOffset ushr 3
                    val bitIndex = 7 - (bitOffset and 7)
                    value = (value shl 1) or ((input[byteIndex].toInt() ushr bitIndex) and 1)
                    bitOffset++
                }
                return value
            }
        }
        val reader = BitReader()
        val output = ByteArrayOutputStream(expectedSize)
        var dictionary = ArrayList<ByteArray>(4096)
        fun reset() {
            dictionary = ArrayList(4096)
            for (value in 0..255) dictionary.add(byteArrayOf(value.toByte()))
            dictionary.add(byteArrayOf())
            dictionary.add(byteArrayOf())
        }
        reset()
        var codeWidth = 9
        var previous: ByteArray? = null
        var sawEnd = false
        while (true) {
            val code = reader.read(codeWidth)
                ?: throw UnsupportedPrintFormatException("TIFF LZW strip ended before its end-of-information code")
            when (code) {
                256 -> {
                    reset()
                    codeWidth = 9
                    previous = null
                    continue
                }
                257 -> {
                    sawEnd = true
                    break
                }
            }
            val entry = when {
                code < dictionary.size -> dictionary[code]
                code == dictionary.size && previous != null -> previous + previous[0]
                else -> throw UnsupportedPrintFormatException("Invalid TIFF LZW code $code")
            }
            if (output.size().toLong() + entry.size > expectedSize) {
                throw UnsupportedPrintFormatException("TIFF LZW strip expands beyond its expected size")
            }
            output.write(entry)
            if (previous != null && dictionary.size < 4096) {
                dictionary.add(previous + entry[0])
                // TIFF's early-change rule advances the width one code before classic LZW.
                if (codeWidth < 12 && dictionary.size == (1 shl codeWidth) - 1) {
                    codeWidth++
                }
            }
            previous = entry
        }
        if (!sawEnd || output.size() != expectedSize) {
            throw UnsupportedPrintFormatException("TIFF LZW strip decoded ${output.size()} bytes; expected $expectedSize")
        }
        return output.toByteArray()
    }

    /** TIFF Deflate (8) and legacy Deflate (32946); accept zlib-wrapped and raw streams. */
    private fun decodeDeflate(input: ByteArray, expectedSize: Int): ByteArray {
        try {
            return inflate(input, expectedSize, nowrap = false)
        } catch (_: UnsupportedPrintFormatException) {
            return inflate(input, expectedSize, nowrap = true)
        }
    }

    private fun inflate(input: ByteArray, expectedSize: Int, nowrap: Boolean): ByteArray {
        val inflater = Inflater(nowrap)
        try {
            inflater.setInput(input)
            val output = ByteArrayOutputStream(minOf(expectedSize, 8192))
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val count = try {
                    inflater.inflate(buffer)
                } catch (error: DataFormatException) {
                    throw UnsupportedPrintFormatException("Invalid TIFF Deflate stream")
                }
                if (count > 0) {
                    if (output.size().toLong() + count > expectedSize) {
                        throw UnsupportedPrintFormatException("TIFF Deflate strip expands beyond its expected size")
                    }
                    output.write(buffer, 0, count)
                } else {
                    if (inflater.needsDictionary()) {
                        throw UnsupportedPrintFormatException("TIFF Deflate stream requires a preset dictionary")
                    }
                    if (inflater.needsInput()) break
                    throw UnsupportedPrintFormatException("TIFF Deflate decoder made no progress")
                }
            }
            if (!inflater.finished() || output.size() != expectedSize) {
                throw UnsupportedPrintFormatException("TIFF Deflate strip decoded ${output.size()} bytes; expected $expectedSize")
            }
            return output.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private fun decodePackBits(input: ByteArray, expectedSize: Int): ByteArray {
        val output = ByteArray(expectedSize)
        var source = 0
        var target = 0
        while (source < input.size && target < expectedSize) {
            val control = input[source++].toInt()
            when {
                control in 0..127 -> {
                    val count = control + 1
                    if (source + count > input.size || target + count > expectedSize) {
                        throw UnsupportedPrintFormatException("Invalid PackBits literal run")
                    }
                    input.copyInto(output, target, source, source + count)
                    source += count
                    target += count
                }
                control in -127..-1 -> {
                    val count = 1 - control
                    if (source >= input.size || target + count > expectedSize) {
                        throw UnsupportedPrintFormatException("Invalid PackBits repeat run")
                    }
                    output.fill(input[source++], target, target + count)
                    target += count
                }
                else -> Unit // -128 is a no-op per PackBits.
            }
        }
        if (target != expectedSize) {
            throw UnsupportedPrintFormatException("PackBits strip decoded $target bytes; expected $expectedSize")
        }
        return output
    }
}
