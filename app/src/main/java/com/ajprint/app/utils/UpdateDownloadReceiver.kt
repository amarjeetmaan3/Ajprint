package com.ajprint.app.utils

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (downloadId < 0L) return

        val prefs = context.getSharedPreferences(UpdateChecker.PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(UpdateChecker.KEY_DOWNLOAD_ID, -2L) != downloadId) return

        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val cursor = manager.query(DownloadManager.Query().setFilterById(downloadId)) ?: return
        val successful = cursor.use {
            if (!it.moveToFirst()) return
            val index = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
            index >= 0 && it.getInt(index) == DownloadManager.STATUS_SUCCESSFUL
        }
        if (!successful) {
            prefs.edit().remove(UpdateChecker.KEY_DOWNLOAD_ID).apply()
            Log.w("AJ_UPDATE", "Update download did not complete successfully")
            return
        }

        val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "ajprint_update.apk")
        if (!file.isFile || file.length() == 0L) {
            prefs.edit().remove(UpdateChecker.KEY_DOWNLOAD_ID).apply()
            Log.w("AJ_UPDATE", "Downloaded APK is missing or empty")
            return
        }
        try {
            val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            prefs.edit().remove(UpdateChecker.KEY_DOWNLOAD_ID).apply()
            context.startActivity(installIntent)
        } catch (e: Exception) {
            Log.e("AJ_UPDATE", "Could not open APK installer", e)
        }
    }
}