package com.ajprint.app.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Shared, bounded raster conversion for thermal and PCL 5 printers.
 * ESC/POS and the PCL 5 monochrome raster path are intentionally explicit;
 * this class does not pretend that a printer supports an unknown language.
 */
object UniversalRasterEncoder {
    data class RasterOptions(
        val maxWidthDots: Int = 576,
        val threshold: Int = 160,
        val dither: Boolean = true
    ) {
        init {
            require(maxWidthDots in 8..65535)
            require(threshold in 0..255)
        }
    }

    fun fitWidth(source: Bitmap, maxWidth: Int): Bitmap {
        require(maxWidth > 0)
        if (source.width <= maxWidth) return source
        val height = max(1, (source.height.toDouble() * maxWidth / source.width).toInt())
        return Bitmap.createScaledBitmap(source, maxWidth, height, true)
    }

    /** Flattens alpha onto white and optionally downsizes without changing aspect ratio. */
    fun normalizeForPrint(source: Bitmap, maxWidth: Int = 0, maxHeight: Int = 0): Bitmap {
        var width = source.width
        var height = source.height
        if (maxWidth > 0 && width > maxWidth) {
            val scale = maxWidth.toDouble() / width
            width = maxWidth
            height = max(1, (height * scale).toInt())
        }
        if (maxHeight > 0 && height > maxHeight) {
            val scale = maxHeight.toDouble() / height
            width = max(1, (width * scale).toInt())
            height = maxHeight
        }
        val scaled = if (width != source.width || height != source.height)
            Bitmap.createScaledBitmap(source, width, height, true) else source
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        return output
    }

    /**
     * Renders Unicode (including Indic scripts) through Android's text layout
     * and font fallback, then rasterizes it. Raw UTF-8 bytes are not a safe
     * substitute for a printer's unknown ESC/POS code page.
     */
    fun unicodeTextToBitmap(text: String, maxWidthDots: Int = 576, textSizePx: Float = 24f): Bitmap {
        require(maxWidthDots > 0 && textSizePx > 0f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidthDots)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(true)
            .setLineSpacing(2f, 1f)
            .build()
        val bitmap = Bitmap.createBitmap(maxWidthDots, max(1, layout.height + 8), Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            save()
            translate(0f, 4f)
            layout.draw(this)
            restore()
        }
        return bitmap
    }

    fun encodeEscPosRaster(source: Bitmap, options: RasterOptions = RasterOptions()): ByteArray {
        val bitmap = fitWidth(source, options.maxWidthDots)
        try {
            val bytesPerRow = (bitmap.width + 7) / 8
            require(bitmap.width.toLong() * bitmap.height <= 25_000_000L) {
                "ESC/POS raster is too large; reduce page size or resolution"
            }
            require(bytesPerRow <= 0xFFFF && bitmap.height <= 0xFFFF) {
                "ESC/POS raster dimensions exceed the GS v 0 command limit"
            }
            val pixels = IntArray(bitmap.width)
            val gray = FloatArray(bitmap.width * bitmap.height)
            for (y in 0 until bitmap.height) {
                bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
                for (x in 0 until bitmap.width) gray[y * bitmap.width + x] = luminanceOnWhite(pixels[x]).toFloat()
            }
            val output = ByteArrayOutputStream(8 + bytesPerRow * bitmap.height)
            output.write(0x1D); output.write(0x76); output.write(0x30); output.write(0x00)
            output.write(bytesPerRow and 0xFF); output.write((bytesPerRow ushr 8) and 0xFF)
            output.write(bitmap.height and 0xFF); output.write((bitmap.height ushr 8) and 0xFF)
            for (y in 0 until bitmap.height) {
                val row = ByteArray(bytesPerRow)
                for (x in 0 until bitmap.width) {
                    val index = y * bitmap.width + x
                    val value = gray[index]
                    if (value < options.threshold) row[x / 8] = (row[x / 8].toInt() or (0x80 ushr (x % 8))).toByte()
                    if (options.dither) {
                        val quantized = if (value < options.threshold) 0f else 255f
                        val error = value - quantized
                        if (x + 1 < bitmap.width) gray[index + 1] += error * 7f / 16f
                        if (y + 1 < bitmap.height) {
                            if (x > 0) gray[index + bitmap.width - 1] += error * 3f / 16f
                            gray[index + bitmap.width] += error * 5f / 16f
                            if (x + 1 < bitmap.width) gray[index + bitmap.width + 1] += error / 16f
                        }
                    }
                }
                output.write(row)
            }
            return output.toByteArray()
        } finally {
            if (bitmap !== source && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    /** PCL 5 monochrome raster with explicit resolution and raster dimensions. */
    fun encodePcl5Raster(
        source: Bitmap,
        dpi: Int = 300,
        options: RasterOptions = RasterOptions(maxWidthDots = 4096)
    ): ByteArray {
        require(dpi in 75..1200) { "PCL 5 DPI must be between 75 and 1200" }
        val bitmap = fitWidth(source, options.maxWidthDots)
        try {
            val bytesPerRow = (bitmap.width + 7) / 8
            require(bitmap.width.toLong() * bitmap.height <= 25_000_000L) {
                "PCL 5 raster is too large; reduce page size or resolution"
            }
            val output = ByteArrayOutputStream()
            output.write("\u001B*t${dpi}R".toByteArray(Charsets.US_ASCII))
            output.write("\u001B*r0F".toByteArray(Charsets.US_ASCII))
            output.write("\u001B*r${bitmap.width}S".toByteArray(Charsets.US_ASCII))
            output.write("\u001B*r${bitmap.height}T".toByteArray(Charsets.US_ASCII))
            output.write("\u001B*r1A".toByteArray(Charsets.US_ASCII))
            val pixels = IntArray(bitmap.width)
            val gray = FloatArray(bitmap.width * bitmap.height)
            for (y in 0 until bitmap.height) {
                bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
                for (x in 0 until bitmap.width) gray[y * bitmap.width + x] = luminanceOnWhite(pixels[x]).toFloat()
            }
            for (y in 0 until bitmap.height) {
                val row = ByteArray(bytesPerRow)
                for (x in 0 until bitmap.width) {
                    val index = y * bitmap.width + x
                    val value = gray[index]
                    if (value < options.threshold) row[x / 8] = (row[x / 8].toInt() or (0x80 ushr (x % 8))).toByte()
                    if (options.dither) {
                        val error = value - if (value < options.threshold) 0f else 255f
                        if (x + 1 < bitmap.width) gray[index + 1] += error * 7f / 16f
                        if (y + 1 < bitmap.height) {
                            if (x > 0) gray[index + bitmap.width - 1] += error * 3f / 16f
                            gray[index + bitmap.width] += error * 5f / 16f
                            if (x + 1 < bitmap.width) gray[index + bitmap.width + 1] += error / 16f
                        }
                    }
                }
                val compressed = encodePcl5PackBits(row)
                if (compressed.size < row.size) {
                    output.write("\u001B*b2M".toByteArray(Charsets.US_ASCII))
                    output.write("\u001B*b${compressed.size}W".toByteArray(Charsets.US_ASCII))
                    output.write(compressed)
                } else {
                    output.write("\u001B*b0M".toByteArray(Charsets.US_ASCII))
                    output.write("\u001B*b${row.size}W".toByteArray(Charsets.US_ASCII))
                    output.write(row)
                }
            }
            output.write("\u001B*rB".toByteArray(Charsets.US_ASCII))
            output.write(0x0C)
            return output.toByteArray()
        } finally {
            if (bitmap !== source && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    internal fun encodePcl5PackBits(input: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        var index = 0
        while (index < input.size) {
            var run = 1
            while (index + run < input.size && input[index + run] == input[index] && run < 128) run++
            if (run >= 2) {
                output.write((1 - run) and 0xFF); output.write(input[index].toInt() and 0xFF); index += run
            } else {
                val start = index; index += run
                while (index < input.size && index - start < 128) {
                    var nextRun = 1
                    while (index + nextRun < input.size && input[index + nextRun] == input[index] && nextRun < 128) nextRun++
                    if (nextRun >= 2 || index - start + nextRun > 128) break
                    index += nextRun
                }
                val length = index - start; output.write(length - 1); output.write(input, start, length)
            }
        }
        return output.toByteArray()
    }

    private fun luminanceOnWhite(color: Int): Int {
        val alpha = Color.alpha(color) / 255f
        val red = Color.red(color) * alpha + 255f * (1f - alpha)
        val green = Color.green(color) * alpha + 255f * (1f - alpha)
        val blue = Color.blue(color) * alpha + 255f * (1f - alpha)
        return (0.2126f * red + 0.7152f * green + 0.0722f * blue).toInt().coerceIn(0, 255)
    }
}
