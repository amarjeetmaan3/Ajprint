package com.ajprint.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // setContentView(R.layout.activity_main) // UI बनने के बाद अन-कमेंट करें

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { handleIntent(it) }
    }

    private fun handleIntent(intent: Intent) {
        var fileUri: Uri? = null

        // जब कोई WhatsApp या File Manager से "Share" दबाएगा
        if (Intent.ACTION_SEND == intent.action && intent.type != null) {
            if (intent.type?.startsWith("application/pdf") == true || intent.type?.startsWith("image/") == true) {
                fileUri = intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        } 
        // जब कोई फाइल पर क्लिक करके "Open With" दबाएगा
        else if (Intent.ACTION_VIEW == intent.action) {
            fileUri = intent.data
        }

        // अगर फाइल मिल गई, तो PrintPreviewActivity खोलें
        if (fileUri != null) {
            val previewIntent = Intent(this, PrintPreviewActivity::class.java)
            previewIntent.putExtra("FILE_URI", fileUri)
            startActivity(previewIntent)
            finish()
        }
    }
}
