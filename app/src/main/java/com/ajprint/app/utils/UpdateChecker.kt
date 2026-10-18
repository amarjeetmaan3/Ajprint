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
    private const val REPO = "amarjeetmaan3/Ajprint"
    const val PREFS = "ajprint_update"
    const val KEY_DOWNLOAD_ID = "download_id"

    data class UpdateInfo(val versionCode: Int, val versionName: String, val downloadUrl: String)

    fun checkForUpdate(currentVersionCode: Int, onResult: (UpdateInfo?) -> Unit) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name", "")
                // Release tags use v1.0.<versionCode>; also accept legacy v<versionCode> tags.
                val normalizedTag = tag.removePrefix("v")
                val remoteVersionCode = normalizedTag.substringAfterLast('.').toIntOrNull()
                    ?: normalizedTag.toIntOrNull()
                    ?: 0
                val versionName = json.optString("name", tag)
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url").takeIf { it.startsWith("https://") }
                            break
                        }
                    }
                }
                onResult(if (remoteVersionCode > currentVersionCode && apkUrl != null)
                    UpdateInfo(remoteVersionCode, versionName, apkUrl) else null)
            } catch (e: Exception) {
                Log.e(TAG, "Update check failed: ${e.message}")
                onResult(null)
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    fun downloadAndInstall(context: Context, downloadUrl: String): Long {
        require(downloadUrl.startsWith("https://")) { "Only HTTPS update URLs are allowed" }
        val request = DownloadManager.Request(Uri.parse(downloadUrl))
            .setTitle("AJPrint Update")
            .setDescription("नया वर्जन डाउनलोड हो रहा है...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "ajprint_update.apk")
            .setMimeType("application/vnd.android.package-archive")
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = manager.enqueue(request)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_DOWNLOAD_ID, id).apply()
        return id
    }
}