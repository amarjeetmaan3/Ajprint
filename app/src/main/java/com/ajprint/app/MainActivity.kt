package com.ajprint.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    // 1. PDF (Documents) चुनने का लॉन्चर
    private val documentPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            openPreview(uri)
        }
    }

    // 2. Photos (Images) चुनने का लॉन्चर
    private val photoPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            openPreview(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // अगर ऐप WhatsApp या शेयर से खुली है तो उसे हैंडल करेगा
        handleIntent(intent)

        // 👉 Documents Button: फाइल मैनेजर खोलेगा (सिर्फ PDF दिखाएगा)
        findViewById<Button>(R.id.btnDocuments).setOnClickListener {
            documentPickerLauncher.launch("application/pdf")
        }

        // 👉 Photos Button: गैलरी खोलेगा (सिर्फ इमेजेज दिखाएगा)
        findViewById<Button>(R.id.btnPhotos).setOnClickListener {
            photoPickerLauncher.launch("image/*")
        }

        // 👉 Webpages Button: (इसके लिए हम बाद में लिंक पेस्ट करने का बॉक्स बनाएंगे)
        findViewById<Button>(R.id.btnWebpages).setOnClickListener {
            Toast.makeText(this, "वेबपेज फीचर अगले अपडेट में आ रहा है!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { handleIntent(it) }
    }

    private fun handleIntent(intent: Intent) {
        var fileUri: Uri? = null

        if (Intent.ACTION_SEND == intent.action && intent.type != null) {
            if (intent.type?.startsWith("application/pdf") == true || intent.type?.startsWith("image/") == true) {
                fileUri = intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        } else if (Intent.ACTION_VIEW == intent.action) {
            fileUri = intent.data
        }

        if (fileUri != null) {
            openPreview(fileUri)
        }
    }

    // फाइल चुनने के बाद उसे प्रीव्यू स्क्रीन पर भेजने का फंक्शन
    private fun openPreview(uri: Uri) {
        val previewIntent = Intent(this, PrintPreviewActivity::class.java)
        previewIntent.putExtra("FILE_URI", uri)
        startActivity(previewIntent)
    }
}
