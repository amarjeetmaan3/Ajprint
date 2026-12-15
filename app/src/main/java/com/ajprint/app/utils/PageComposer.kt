package com.ajprint.app.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import com.ajprint.app.printing.GridPosition
import com.ajprint.app.printing.Margin
import com.ajprint.app.printing.Orientation
import com.ajprint.app.printing.PageScaling
import com.ajprint.app.printing.PrintJobSettings
import kotlin.math.min

/** Applies paper profile, orientation, margins, scaling and placement to each page. */
object PageComposer {
    private const val MAX_CANVAS_PIXELS = 10_000_000L

    fun compose(source: Bitmap, settings: PrintJobSettings): Bitmap {
        val dimensions = paperDimensions(settings.paperSize, settings.targetDpi)
        val landscape = settings.orientation == Orientation.LANDSCAPE
        val canvasW = if (landscape) dimensions.second else dimensions.first
        val canvasH = if (landscape) dimensions.first else dimensions.second
        val marginPx = marginPixels(settings.margin, canvasW)
        val usableW = (canvasW - marginPx * 2).coerceAtLeast(1)
        val usableH = (canvasH - marginPx * 2).coerceAtLeast(1)

        val rotated = applyOrientation(source, settings.orientation)
        val scaled = applyScaling(
            rotated, settings.pageScaling, settings.customScalePercent.coerceIn(10, 200),
            usableW, usableH
        )
        val output = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            canvas.drawColor(Color.WHITE)
            val (x, y) = positionOffset(
                settings.position, canvasW, canvasH, scaled.width, scaled.height, marginPx
            )
            canvas.drawBitmap(scaled, x, y, null)
            return output
        } catch (e: Exception) {
            output.recycle()
            throw e
        } finally {
            if (scaled !== source && scaled !== rotated && !scaled.isRecycled) scaled.recycle()
            if (rotated !== source && !rotated.isRecycled) rotated.recycle()
        }
    }

    private fun paperDimensions(paper: String, dpi: Int): Pair<Int, Int> {
        val d = dpi.coerceIn(72, 600).toFloat()
        val mm = when (paper.trim().uppercase()) {
            "LETTER" -> (215.9f to 279.4f)
            "LEGAL" -> (215.9f to 355.6f)
            "4X6", "4×6" -> (101.6f to 152.4f)
            // Approximate printable widths for common 58/80 mm thermal rolls.
            "58MM", "58 MM" -> (48f to 200f)
            "80MM", "80 MM" -> (72f to 200f)
            else -> (210f to 297f) // A4 default
        }
        var width = (mm.first / 25.4f * d).toInt().coerceAtLeast(1)
        var height = (mm.second / 25.4f * d).toInt().coerceAtLeast(1)
        val pixels = width.toLong() * height.toLong()
        if (pixels > MAX_CANVAS_PIXELS) {
            val factor = kotlin.math.sqrt(MAX_CANVAS_PIXELS.toDouble() / pixels).toFloat()
            width = (width * factor).toInt().coerceAtLeast(1)
            height = (height * factor).toInt().coerceAtLeast(1)
        }
        return width to height
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Orientation): Bitmap {
        if (orientation != Orientation.LANDSCAPE) return bitmap
        val matrix = Matrix().apply { postRotate(90f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun marginPixels(margin: Margin, canvasW: Int): Int = when (margin) {
        Margin.NO_MARGIN -> 0
        Margin.PRINTABLE_AREA -> (canvasW * 0.02).toInt()
        Margin.NARROW -> (canvasW * 0.03).toInt()
        Margin.NORMAL -> (canvasW * 0.06).toInt()
        Margin.WIDE -> (canvasW * 0.10).toInt()
    }

    private fun applyScaling(
        bitmap: Bitmap,
        scaling: PageScaling,
        customPercent: Int,
        usableW: Int,
        usableH: Int
    ): Bitmap {
        val factor = when (scaling) {
            PageScaling.ACTUAL_SIZE -> 1f
            PageScaling.CUSTOM -> customPercent / 100f
            PageScaling.SCALE_TO_FIT -> min(usableW.toFloat() / bitmap.width, usableH.toFloat() / bitmap.height)
            PageScaling.SHRINK_TO_FIT -> min(1f, min(usableW.toFloat() / bitmap.width, usableH.toFloat() / bitmap.height))
        }
        if (factor == 1f) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).toInt().coerceAtLeast(1),
            (bitmap.height * factor).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun positionOffset(
        position: GridPosition, canvasW: Int, canvasH: Int, w: Int, h: Int, margin: Int
    ): Pair<Float, Float> {
        val left = margin.toFloat()
        val right = (canvasW - margin - w).toFloat()
        val centerX = (canvasW - w) / 2f
        val top = margin.toFloat()
        val bottom = (canvasH - margin - h).toFloat()
        val centerY = (canvasH - h) / 2f
        return when (position) {
            GridPosition.TOP_LEFT -> left to top
            GridPosition.TOP_MIDDLE -> centerX to top
            GridPosition.TOP_RIGHT -> right to top
            GridPosition.MIDDLE_LEFT -> left to centerY
            GridPosition.CENTER -> centerX to centerY
            GridPosition.MIDDLE_RIGHT -> right to centerY
            GridPosition.BOTTOM_LEFT -> left to bottom
            GridPosition.BOTTOM_MIDDLE -> centerX to bottom
            GridPosition.BOTTOM_RIGHT -> right to bottom
        }
    }
}
