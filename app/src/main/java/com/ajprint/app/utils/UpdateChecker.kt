package com.ajprint.app.utils

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    private const val TAG = "AJ_UPDATE"
    private const val REPO = "amarjeetmaan3/AJPrint" // ⚠️ यहां अपना GitHub username/repo डालें, जैसे "amarjeetmaan/AJPrint"

    data class UpdateInfo(val versionCode: Int, val versionName: String, val downloadUrl: String)

    fun checkForUpdate(currentVersionCode: Int, onResult: (UpdateInfo?) -> Unit) {
        Thread {
            try {
                val url = URL("https://api.github.com/repos/$REPO/releases/latest")
                val conn = url.openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.connectTimeout = 8000
                val response = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(response)

                val tag = json.getString("tag_name") // जैसे "v3"
                val remoteVersionCode = tag.removePrefix("v").toIntOrNull() ?: 0
                val versionName = json.optString("name", tag)

                var apkUrl: String? = null
                val assets = json.getJSONArray("assets")
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.getString("name").endsWith(".apk")) {
                        apkUrl = asset.getString("browser_download_url")
                        break
                    }
                }

                if (remoteVersionCode > currentVersionCode && apkUrl != null) {
                    onResult(UpdateInfo(remoteVersionCode, versionName, apkUrl))
                } else {
                    onResult(null)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Update check failed: ${e.message}")
                onResult(null)
            }
        }.start()
    }

    fun downloadAndInstall(context: Context, downloadUrl: String) {
        val request = DownloadManager.Request(Uri.parse(downloadUrl))
            .setTitle("AJPrint Update")
            .setDescription("नया वर्जन डाउनलोड हो रहा है...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "ajprint_update.apk")
            .setMimeType("application/vnd.android.package-archive")

        val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        downloadManager.enqueue(request)
    }
}
