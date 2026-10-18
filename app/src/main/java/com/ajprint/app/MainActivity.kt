package com.ajprint.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts
import com.ajprint.app.utils.LocaleHelper
import com.ajprint.app.utils.UpdateChecker

class MainActivity : BaseActivity() {

    private val documentPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    private val photoPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    private var pendingUpdateUrl: String? = null

    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val url = pendingUpdateUrl
        pendingUpdateUrl = null
        if (url != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.canRequestPackageInstalls()) {
            UpdateChecker.downloadAndInstall(this, url)
        }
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
            recreate()
        }

        findViewById<Button>(R.id.btnCheckUpdates).setOnClickListener {
            checkForAppUpdate(showUpToDateMessage = true)
        }

        // Automatically check on launch; users can also check manually from the home screen.
        checkForAppUpdate()
    }

    private fun checkForAppUpdate(showUpToDateMessage: Boolean = false) {
        val currentVersionCode = packageManager.getPackageInfo(packageName, 0).let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode.toInt() else @Suppress("DEPRECATION") it.versionCode
        }
        UpdateChecker.checkForUpdate(currentVersionCode) { info ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (info != null) {
                    AlertDialog.Builder(this)
                        .setTitle("नया वर्जन उपलब्ध है")
                        .setMessage("वर्जन ${info.versionName} आ गया है। अभी अपडेट करें?")
                        .setPositiveButton("डाउनलोड और अपडेट") { _, _ ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                                pendingUpdateUrl = info.downloadUrl
                                installPermissionLauncher.launch(
                                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                                )
                            } else {
                                UpdateChecker.downloadAndInstall(this, info.downloadUrl)
                            }
                        }
                        .setNegativeButton("बाद में", null)
                        .show()
                } else if (showUpToDateMessage) {
                    AlertDialog.Builder(this)
                        .setTitle("अपडेट")
                        .setMessage("आपका ऐप अभी नवीनतम वर्जन पर है, या अपडेट की जानकारी उपलब्ध नहीं है।")
                        .setPositiveButton("ठीक है", null)
                        .show()
                }
            }
        }
    }

    private fun openPreview(uri: Uri) {
        val previewIntent = Intent(this, PrintPreviewActivity::class.java)
        previewIntent.putExtra("FILE_URI", uri.toString())
        startActivity(previewIntent)
    }
}
