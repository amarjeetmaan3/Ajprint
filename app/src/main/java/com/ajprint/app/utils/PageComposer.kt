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

/** हर पेज पर यूज़र की Size & Layout सेटिंग्स को असल में लागू करना — सिर्फ UI नहीं */
object PageComposer {

    private const val CANVAS_W = 2480 // A4 @ ~300dpi
    private const val CANVAS_H = 3508

    fun compose(source: Bitmap, settings: PrintJobSettings): Bitmap {
        val rotated = applyOrientation(source, settings.orientation)
        val canvasW = if (settings.orientation == Orientation.LANDSCAPE) CANVAS_H else CANVAS_W
        val canvasH = if (settings.orientation == Orientation.LANDSCAPE) CANVAS_W else CANVAS_H

        val marginPx = marginPixels(settings.margin, canvasW)
        val usableW = canvasW - marginPx * 2
        val usableH = canvasH - marginPx * 2
        val scaled = applyScaling(rotated, settings.pageScaling, settings.customScalePercent, usableW, usableH)

        val output = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            canvas.drawColor(Color.WHITE)
            val (x, y) = positionOffset(settings.position, canvasW, canvasH, scaled.width, scaled.height, marginPx)
            canvas.drawBitmap(scaled, x, y, null)
            return output
        } catch (e: Exception) {
            output.recycle()
            throw e
        } finally {
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
            if (rotated !== source && rotated !== scaled && !rotated.isRecycled) rotated.recycle()
        }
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

    private fun applyScaling(bitmap: Bitmap, scaling: PageScaling, customPercent: Int, usableW: Int, usableH: Int): Bitmap {
        return when (scaling) {
            PageScaling.ACTUAL_SIZE -> bitmap
            PageScaling.CUSTOM -> {
                val f = customPercent / 100f
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
            }
            PageScaling.SCALE_TO_FIT -> {
                val s = min(usableW.toFloat() / bitmap.width, usableH.toFloat() / bitmap.height)
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * s).toInt(), (bitmap.height * s).toInt(), true)
            }
            PageScaling.SHRINK_TO_FIT -> {
                val s = min(usableW.toFloat() / bitmap.width, usableH.toFloat() / bitmap.height)
                if (s < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * s).toInt(), (bitmap.height * s).toInt(), true) else bitmap
            }
        }
    }

    private fun positionOffset(position: GridPosition, canvasW: Int, canvasH: Int, w: Int, h: Int, margin: Int): Pair<Float, Float> {
        val left = margin.toFloat(); val right = (canvasW - margin - w).toFloat(); val centerX = (canvasW - w) / 2f
        val top = margin.toFloat(); val bottom = (canvasH - margin - h).toFloat(); val centerY = (canvasH - h) / 2f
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
