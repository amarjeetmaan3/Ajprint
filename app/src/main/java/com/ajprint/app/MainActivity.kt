package com.ajprint.app

import android.app.AlertDialog
import android.content.Context
import android.app.DownloadManager
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts
import com.ajprint.app.utils.LocaleHelper
import com.ajprint.app.utils.UpdateChecker
import com.ajprint.app.utils.UpdateDownloadReceiver

class MainActivity : BaseActivity() {

    private val documentPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    private val photoPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) openPreview(uri)
    }

    private val downloadReceiver = UpdateDownloadReceiver()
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
            recreate() // नई भाषा तुरंत लागू करने के लिए स्क्रीन रीलोड
        }

        registerReceiver(
            downloadReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Context.RECEIVER_EXPORTED else 0
        )
        checkForAppUpdate()
    }

    private fun checkForAppUpdate() {
        val currentVersionCode = packageManager.getPackageInfo(packageName, 0).let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode.toInt() else @Suppress("DEPRECATION") it.versionCode
        }
        UpdateChecker.checkForUpdate(currentVersionCode) { info ->
            if (info != null) {
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("नया वर्जन उपलब्ध है")
                        .setMessage("वर्जन ${info.versionName} आ गया है। अभी अपडेट करें?")
                        .setPositiveButton("डाउनलोड करें") { _, _ ->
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
                }
            }
        }
    }

    private fun openPreview(uri: Uri) {
        val previewIntent = Intent(this, PrintPreviewActivity::class.java)
        previewIntent.putExtra("FILE_URI", uri.toString())
        startActivity(previewIntent)
    }

    override fun onDestroy() {
        unregisterReceiver(downloadReceiver)
        super.onDestroy()
    }
}
