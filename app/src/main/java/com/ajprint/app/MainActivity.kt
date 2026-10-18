package com.ajprint.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.PopupMenu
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

        findViewById<Button>(R.id.btnLangEnglish).setOnClickListener { changeLanguage(LocaleHelper.ENGLISH) }
        findViewById<Button>(R.id.btnLangHindi).setOnClickListener { changeLanguage(LocaleHelper.HINDI) }
        findViewById<Button>(R.id.btnLangPunjabi).setOnClickListener { changeLanguage(LocaleHelper.PUNJABI) }
        val selected = LocaleHelper.getSavedLanguage(this)
        val selectedId = when (selected) {
            LocaleHelper.HINDI -> R.id.btnLangHindi
            LocaleHelper.PUNJABI -> R.id.btnLangPunjabi
            else -> R.id.btnLangEnglish
        }
        findViewById<Button>(selectedId).isSelected = true

        findViewById<Button>(R.id.btnMore).setOnClickListener { anchor ->
            val menu = PopupMenu(this, anchor)
            menu.menu.add(0, MENU_PRIVACY, 0, getString(R.string.menu_privacy_policy))
            menu.menu.add(0, MENU_UPDATES, 1, getString(R.string.menu_updates))
            menu.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_PRIVACY -> startActivity(Intent(this, PrivacyPolicyActivity::class.java))
                    MENU_UPDATES -> startActivity(Intent(this, UpdatesActivity::class.java))
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
            menu.show()
        }
    }

    private fun changeLanguage(language: String) {
        if (LocaleHelper.getSavedLanguage(this) != language) {
            LocaleHelper.saveLanguage(this, language)
            recreate()
        }
    }

    private fun openPreview(uri: Uri) {
        val previewIntent = Intent(this, PrintPreviewActivity::class.java)
        previewIntent.putExtra("FILE_URI", uri.toString())
        startActivity(previewIntent)
    }

    companion object {
        private const val MENU_PRIVACY = 1001
        private const val MENU_UPDATES = 1002
    }
}
