package com.ajprint.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // यह लाइन सफेद स्क्रीन को हटाकर आपका डिज़ाइन सेट कर देगी
        setContentView(R.layout.activity_main) 

        handleIntent(intent)

        // बटन्स को चालू करना
        findViewById<Button>(R.id.btnDocuments).setOnClickListener {
            Toast.makeText(this, "Document Picker Open Hoga", Toast.LENGTH_SHORT).show()
            // यहाँ हम बाद में फाइल मैनेजर खोलने का कोड डालेंगे
        }

        findViewById<Button>(R.id.btnPhotos).setOnClickListener {
            Toast.makeText(this, "Gallery Open Hogi", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnWebpages).setOnClickListener {
            Toast.makeText(this, "Browser Open Hoga", Toast.LENGTH_SHORT).show()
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
            val previewIntent = Intent(this, PrintPreviewActivity::class.java)
            previewIntent.putExtra("FILE_URI", fileUri)
            startActivity(previewIntent)
            finish()
        }
    }
}
