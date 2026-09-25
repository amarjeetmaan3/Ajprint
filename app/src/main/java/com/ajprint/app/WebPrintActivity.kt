package com.ajprint.app

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Toast
import com.ajprint.app.utils.PendingBitmapHolder

class WebPrintActivity : BaseActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_web_print)

        val etUrl = findViewById<EditText>(R.id.etUrl)
        val progress = findViewById<ProgressBar>(R.id.webProgress)
        webView = findViewById(R.id.webView)
        webView.settings.javaScriptEnabled = true

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                progress.visibility = View.GONE
            }
        }

        findViewById<Button>(R.id.btnLoad).setOnClickListener {
            var url = etUrl.text.toString().trim()
            if (url.isEmpty()) return@setOnClickListener
            if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
            progress.visibility = View.VISIBLE
            webView.loadUrl(url)
        }

        findViewById<Button>(R.id.btnPrintPage).setOnClickListener { capturePageAsBitmaps() }
    }

    /** पूरे वेबपेज को एक लंबे Bitmap में draw करना, फिर A4-अनुपात पेज-हाइट के हिसाब से टुकड़ों में बांटना */
    private fun capturePageAsBitmaps() {
        val contentHeight = (webView.contentHeight * webView.scale).toInt()
        val width = webView.width
        if (contentHeight <= 0 || width <= 0) {
            Toast.makeText(this, "पहले कोई पेज लोड करें और लोड होने का इंतज़ार करें", Toast.LENGTH_SHORT).show()
            return
        }

        val fullBitmap = Bitmap.createBitmap(width, contentHeight, Bitmap.Config.ARGB_8888)
        webView.draw(Canvas(fullBitmap))

        val pageHeight = (width * 1.414).toInt() // A4 अनुपात ≈ 1:1.414
        val pageCount = (contentHeight + pageHeight - 1) / pageHeight
        val pages = mutableListOf<Bitmap>()

        for (i in 0 until pageCount) {
            val top = i * pageHeight
            val height = minOf(pageHeight, contentHeight - top)
            if (height <= 0) continue
            pages.add(Bitmap.createBitmap(fullBitmap, 0, top, width, height))
        }

        PendingBitmapHolder.bitmaps = pages
        val intent = Intent(this, PrintPreviewActivity::class.java)
        intent.putExtra("SOURCE_TYPE", "WEBPAGE_BITMAPS")
        startActivity(intent)
    }
}
