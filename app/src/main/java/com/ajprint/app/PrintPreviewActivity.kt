package com.ajprint.app

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.databinding.ActivityPreviewBinding
import com.ajprint.app.printing.PrintJobSettings
import com.ajprint.app.printing.WifiPrintEngine
import com.ajprint.app.utils.PdfRenderHelper
import com.google.android.material.bottomsheet.BottomSheetDialog

class PrintPreviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPreviewBinding
    private var fileUri: Uri? = null
    private var fileType: String? = null
    private val printJobSettings = PrintJobSettings()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Intent से URI रिसीव करना
        val uriString = intent.getStringExtra("FILE_URI")
        fileType = intent.getStringExtra("FILE_TYPE")

        if (uriString != null) {
            fileUri = Uri.parse(uriString)
            loadPreview(fileUri!!)
        } else {
            Toast.makeText(this, getString(R.string.error_no_file), Toast.LENGTH_SHORT).show()
            finish()
        }

        // Print बटन पर क्लिक करने से Bottom Sheet Settings खुलेगी
        binding.btnPrintSettings.setOnClickListener {
            showPrintSettingsBottomSheet()
        }
    }

    private fun loadPreview(uri: Uri) {
        if (fileType == "PDF") {
            val renderHelper = PdfRenderHelper(this)
            val bitmap = renderHelper.generatePreviewBitmap(uri)
            if (bitmap != null) {
                binding.ivPreview.setImageBitmap(bitmap)
            } else {
                Toast.makeText(this, "Failed to load PDF preview", Toast.LENGTH_SHORT).show()
            }
        } else {
            // इमेज को सीधा लोड करें
            binding.ivPreview.setImageURI(uri)
        }
    }

    private fun showPrintSettingsBottomSheet() {
        val bottomSheetDialog = BottomSheetDialog(this)
        bottomSheetDialog.setContentView(R.layout.bottom_sheet_settings)

        val btnConfirmPrint = bottomSheetDialog.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnConfirmPrint)

        btnConfirmPrint?.setOnClickListener {
            bottomSheetDialog.dismiss()
            executePrintJob()
        }

        bottomSheetDialog.show()
    }

    private fun executePrintJob() {
        fileUri?.let { uri ->
            // अभी के लिए WiFi इंजन का इस्तेमाल किया गया है। 
            // यहाँ हम OTG डिटेक्शन लॉजिक लगाकर UsbOtgPrintEngine को भी कॉल कर सकते हैं।
            val wifiEngine = WifiPrintEngine(this)
            wifiEngine.printDocument(uri, "AJ_Print_Document", printJobSettings)
            Toast.makeText(this, "Sending to printer...", Toast.LENGTH_SHORT).show()
        }
    }
}
