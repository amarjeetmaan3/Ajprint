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
    // Public metadata lives in the shared AJ Updates repository; app source stays private.
    private const val UPDATE_MANIFEST =
        "https://raw.githubusercontent.com/amarjeetmaan3/Ajupdates/main/apps/ajprint.json"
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
                connection = URL(UPDATE_MANIFEST).openConnection() as HttpURLConnection
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Cache-Control", "no-cache")
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.instanceFollowRedirects = true
                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    throw IOException("Update manifest HTTP $responseCode. Check AJ Updates public manifest.")
                }

                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val appId = json.optString("appId", "")
                if (appId.isNotBlank() && appId != "ajprint") {
                    throw IOException("Update manifest appId does not match AJ Print")
                }
                val remoteVersionCode = json.optInt("versionCode", 0)
                // latestVersion is the shared AJ Updates format; versionName remains supported for older manifests.
                val versionName = json.optString("latestVersion", json.optString("versionName", ""))
                val apkUrl = json.optString("apkUrl", "")
                if (remoteVersionCode <= 0 || versionName.isBlank()) {
                    throw IOException("Update manifest has invalid versionCode/latestVersion")
                }
                if (!apkUrl.startsWith("https://github.com/amarjeetmaan3/Ajupdates/releases/download/")) {
                    throw IOException("Update manifest apkUrl must point to a public AJ Updates release")
                }

                if (remoteVersionCode > currentVersionCode) {
                    onResult(UpdateCheckResult(info = UpdateInfo(remoteVersionCode, versionName, apkUrl)))
                } else {
                    onResult(UpdateCheckResult(isLatest = true))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Update check failed: ${e.message}", e)
                onResult(UpdateCheckResult(errorMessage = e.message ?: "Network error"))
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    fun downloadAndInstall(context: Context, downloadUrl: String): Long {
        require(downloadUrl.startsWith("https://github.com/amarjeetmaan3/Ajupdates/releases/download/")) {
            "Only public AJ Updates HTTPS release URLs are allowed"
        }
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
