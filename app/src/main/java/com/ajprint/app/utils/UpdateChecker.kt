package com.ajprint.app.utils

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    private const val TAG = "AJ_UPDATE"
    private const val REPO = "amarjeetmaan3/Ajprint"
    const val PREFS = "ajprint_update"
    const val KEY_DOWNLOAD_ID = "download_id"

    data class UpdateInfo(val versionCode: Int, val versionName: String, val downloadUrl: String)
    data class UpdateCheckResult(
        val info: UpdateInfo? = null,
        val isLatest: Boolean = false,
        val errorMessage: String? = null
    )

    fun checkForUpdate(currentVersionCode: Int, onResult: (UpdateCheckResult) -> Unit) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    throw IOException("HTTP $responseCode")
                }
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name", "")
                val normalizedTag = tag.removePrefix("v")
                val remoteVersionCode = normalizedTag.substringAfterLast('.').toIntOrNull()
                    ?: normalizedTag.toIntOrNull()
                    ?: 0
                if (remoteVersionCode <= 0) throw IOException("Invalid release version")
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
                if (remoteVersionCode > currentVersionCode) {
                    if (apkUrl == null) throw IOException("Release has no APK asset")
                    onResult(UpdateCheckResult(info = UpdateInfo(remoteVersionCode, versionName, apkUrl)))
                } else {
                    onResult(UpdateCheckResult(isLatest = true))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Update check failed: ${e.message}")
                onResult(UpdateCheckResult(errorMessage = e.message ?: "Network error"))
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
