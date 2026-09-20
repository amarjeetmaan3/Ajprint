package com.ajprint.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    // फिक्स: यहाँ 'var' मिसिंग था, जो कोड को क्रैश कर देता
    private lateinit var binding: ActivityMainBinding

    private val pdfPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { openPrintPreview(it, "PDF") }
    }

    private val imagePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { openPrintPreview(it, "IMAGE") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupClickListeners()
        handleIncomingIntents(intent)
    }

    private fun setupClickListeners() {
        binding.btnDocuments.setOnClickListener {
            pdfPickerLauncher.launch("application/pdf")
        }

        binding.btnPhotos.setOnClickListener {
            imagePickerLauncher.launch("image/*")
        }

        binding.btnWebpages.setOnClickListener {
            Toast.makeText(this, "Webpage printing coming soon", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleIncomingIntents(intent: Intent?) {
        if (intent == null) return

        val action = intent.action
        val type = intent.type

        if (Intent.ACTION_SEND == action && type != null) {
            val uri: Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM)
            uri?.let {
                val fileType = if (type.startsWith("image/")) "IMAGE" else "PDF"
                openPrintPreview(it, fileType)
            }
        } else if (Intent.ACTION_VIEW == action && type != null) {
            val uri: Uri? = intent.data
            uri?.let {
                openPrintPreview(it, "PDF")
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIncomingIntents(intent)
    }

    private fun openPrintPreview(fileUri: Uri, fileType: String) {
        val intent = Intent(this, PrintPreviewActivity::class.java).apply {
            putExtra("FILE_URI", fileUri.toString())
            putExtra("FILE_TYPE", fileType)
        }
        startActivity(intent)
    }
}
        binding.btnPhotos.setOnClickListener {
            imagePickerLauncher.launch("image/*")
        }

        binding.btnWebpages.setOnClickListener {
            // Webpage URL logic will be implemented here
            Toast.makeText(this, "Webpage printing coming soon", Toast.LENGTH_SHORT).show()
        }
    }

    // Handle "Share To" & "Open With" from other apps
    private fun handleIncomingIntents(intent: Intent?) {
        if (intent == null) return

        val action = intent.action
        val type = intent.type

        if (Intent.ACTION_SEND == action && type != null) {
            val uri: Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM)
            uri?.let {
                val fileType = if (type.startsWith("image/")) "IMAGE" else "PDF"
                openPrintPreview(it, fileType)
            }
        } else if (Intent.ACTION_VIEW == action && type != null) {
            val uri: Uri? = intent.data
            uri?.let {
                openPrintPreview(it, "PDF")
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIncomingIntents(intent)
    }

    private fun openPrintPreview(fileUri: Uri, fileType: String) {
        val intent = Intent(this, PrintPreviewActivity::class.java).apply {
            putExtra("FILE_URI", fileUri.toString())
            putExtra("FILE_TYPE", fileType)
        }
        startActivity(intent)
    }
}
