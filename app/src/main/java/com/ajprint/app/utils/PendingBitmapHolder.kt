package com.ajprint.app.utils

import android.graphics.Bitmap

/** बड़े Bitmap लिस्ट को Activities के बीच पास करने के लिए (Intent Extra में bitmap भेजना सुरक्षित/भरोसेमंद नहीं) */
object PendingBitmapHolder {
    var bitmaps: List<Bitmap>? = null
}
