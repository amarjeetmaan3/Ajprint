package com.ajprint.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    // PDF चुनने का लॉन्चर
    private val documentPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    // Photos चुनने का लॉन्चर
    private val photoPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 1. Documents बटन - PDF फाइल मैनेजर खोलेगा
        findViewById<Button>(R.id.btnDocuments).setOnClickListener {
            documentPickerLauncher.launch("application/pdf")
        }

        // 2. Photos बटन - गैलरी खोलेगा
        findViewById<Button>(R.id.btnPhotos).setOnClickListener {
            photoPickerLauncher.launch("image/*")
        }

        // 3. Webpages बटन
        findViewById<Button>(R.id.btnWebpages).setOnClickListener {
            Toast.makeText(this, "वेबपेज फीचर जल्द आ रहा है", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openPreview(uri: Uri) {
        val previewIntent = Intent(this, PrintPreviewActivity::class.java)
        // URI को प्रीव्यू स्क्रीन पर भेज रहे हैं
        previewIntent.putExtra("FILE_URI", uri.toString()) 
        startActivity(previewIntent)
    }
}
