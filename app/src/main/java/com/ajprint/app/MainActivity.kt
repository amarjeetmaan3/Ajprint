package com.ajprint.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts
import com.ajprint.app.utils.LocaleHelper

class MainActivity : BaseActivity() {

    private val documentPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    private val photoPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.btnDocuments).setOnClickListener {
            documentPickerLauncher.launch("application/pdf")
        }

        findViewById<Button>(R.id.btnPhotos).setOnClickListener {
            photoPickerLauncher.launch("image/*")
        }

        findViewById<Button>(R.id.btnWebpages).setOnClickListener {
            startActivity(Intent(this, WebPrintActivity::class.java))
        }

        val btnLanguage = findViewById<Button>(R.id.btnLanguage)
        btnLanguage.text = getString(R.string.btn_language)
        btnLanguage.setOnClickListener {
            val current = LocaleHelper.getSavedLanguage(this)
            LocaleHelper.saveLanguage(this, LocaleHelper.nextLanguage(current))
            recreate() // नई भाषा तुरंत लागू करने के लिए स्क्रीन रीलोड
        }
    }

    private fun openPreview(uri: Uri) {
        val previewIntent = Intent(this, PrintPreviewActivity::class.java)
        previewIntent.putExtra("FILE_URI", uri.toString())
        startActivity(previewIntent)
    }
}
