package com.ajprint.app.printing

import android.graphics.Bitmap
import android.graphics.Color
import com.hp.jipp.model.Sides
import com.hp.jipp.pdl.ColorSpace
import com.hp.jipp.pdl.OutputSettings
import com.hp.jipp.pdl.RenderableDocument
import com.hp.jipp.pdl.RenderablePage
import com.hp.jipp.pdl.pclm.PclmSettings
import com.hp.jipp.pdl.pclm.PclmWriter
import java.io.OutputStream

/**
 * Encodes bitmap pages as a standards-based PCLm document.
 *
 * HP's PCLm writer consumes page strips, so this adapter allocates only a small
 * pixel buffer for each strip rather than another full-page pixel array.
 */
internal object PclmBitmapEncoder {
    private const val PRINT_DPI = 300
    private const val STRIP_HEIGHT = 32

    fun write(bitmaps: List<Bitmap>, output: OutputStream) {
        require(bitmaps.isNotEmpty()) { "No pages to encode" }
        require(bitmaps.all { !it.isRecycled && it.width > 0 && it.height > 0 }) {
            "A page bitmap is unavailable"
        }

        val document = object : RenderableDocument() {
            override val dpi: Int = PRINT_DPI

            override fun iterator(): Iterator<RenderablePage> = bitmaps.map { bitmap ->
                object : RenderablePage(bitmap.width, bitmap.height) {
                    override fun render(
                        yOffset: Int,
                        swathHeight: Int,
                        colorSpace: ColorSpace,
                        byteArray: ByteArray
                    ) {
                        require(colorSpace == ColorSpace.Grayscale) {
                            "AJ Print PCLm encoder currently emits monochrome grayscale pages"
                        }
                        require(yOffset >= 0 && swathHeight > 0 && yOffset + swathHeight <= bitmap.height)
                        val pixels = IntArray(bitmap.width * swathHeight)
                        bitmap.getPixels(pixels, 0, bitmap.width, 0, yOffset, bitmap.width, swathHeight)
                        var outputIndex = 0
                        for (pixel in pixels) {
                            val alpha = Color.alpha(pixel)
                            val red = blendOnWhite(Color.red(pixel), alpha)
                            val green = blendOnWhite(Color.green(pixel), alpha)
                            val blue = blendOnWhite(Color.blue(pixel), alpha)
                            val gray = (0.2126 * red + 0.7152 * green + 0.0722 * blue).toInt()
                            byteArray[outputIndex++] = gray.toByte()
                        }
                    }
                }
            }.iterator()
        }

        val outputSettings = OutputSettings(
            colorSpace = ColorSpace.Grayscale,
            sides = Sides.oneSided,
            copies = 1
        )
        val settings = PclmSettings(output = outputSettings, stripHeight = STRIP_HEIGHT)
        PclmWriter(output, settings).use { writer ->
            writer.write(document)
        }
    }

    private fun blendOnWhite(channel: Int, alpha: Int): Int =
        (channel * alpha + 255 * (255 - alpha)) / 255
}
