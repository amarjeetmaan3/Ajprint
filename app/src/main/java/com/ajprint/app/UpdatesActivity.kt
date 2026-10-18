package com.ajprint.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ajprint.app.utils.UpdateChecker

class UpdatesActivity : BaseActivity() {
    private lateinit var status: TextView
    private lateinit var downloadButton: Button
    private var downloadUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
            setBackgroundColor(0xFFF5F5F5.toInt())
        }
        val title = TextView(this).apply {
            text = getString(R.string.menu_updates)
            textSize = 26f
            setTextColor(0xFF123B67.toInt())
            setPadding(0, 0, 0, dp(18))
        }
        val currentVersion = TextView(this).apply {
            text = getString(R.string.current_version, installedVersion())
            textSize = 17f
            setTextColor(0xFF222222.toInt())
            setPadding(0, 0, 0, dp(18))
        }
        status = TextView(this).apply {
            text = getString(R.string.update_press_check)
            textSize = 16f
            setTextColor(0xFF333333.toInt())
            setPadding(0, 0, 0, dp(18))
        }
        val checkButton = Button(this).apply {
            text = getString(R.string.check_updates)
            setOnClickListener { checkUpdates() }
        }
        downloadButton = Button(this).apply {
            text = getString(R.string.download_update)
            visibility = android.view.View.GONE
            setOnClickListener {
                val url = downloadUrl
                if (url != null) {
                    try {
                        UpdateChecker.downloadAndInstall(this@UpdatesActivity, url)
                        status.text = getString(R.string.update_downloading)
                    } catch (e: Exception) {
                        status.text = getString(R.string.update_download_error, e.message ?: "")
                    }
                }
            }
        }
        val backButton = Button(this).apply {
            text = getString(R.string.back)
            setOnClickListener { finish() }
        }
        root.addView(title)
        root.addView(currentVersion)
        root.addView(status)
        root.addView(checkButton)
        root.addView(downloadButton)
        root.addView(backButton)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun checkUpdates() {
        downloadUrl = null
        downloadButton.visibility = android.view.View.GONE
        status.text = getString(R.string.update_checking)
        UpdateChecker.checkForUpdate(installedVersionCode()) { result ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    result.info != null -> {
                        downloadUrl = result.info.downloadUrl
                        status.text = getString(R.string.update_available, result.info.versionName)
                        downloadButton.visibility = android.view.View.VISIBLE
                    }
                    result.isLatest -> status.text = getString(R.string.update_latest)
                    else -> status.text = getString(R.string.update_check_failed, result.errorMessage ?: "")
                }
            }
        }
    }

    private fun installedVersion(): String {
        val info = packageManager.getPackageInfo(packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        return "${info.versionName} ($code)"
    }

    private fun installedVersionCode(): Int {
        val info = packageManager.getPackageInfo(packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
