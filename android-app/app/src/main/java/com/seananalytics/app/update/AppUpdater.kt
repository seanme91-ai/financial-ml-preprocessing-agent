package com.seananalytics.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.seananalytics.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val commit: String,
    val builtAt: String,
    val apkUrl: String,
    val notes: String
) {
    fun isNewerThanInstalled(): Boolean {
        if (versionCode > BuildConfig.VERSION_CODE) return true
        if (commit.isNotBlank() && BuildConfig.GIT_COMMIT != "local" && commit != BuildConfig.GIT_COMMIT) {
            return true
        }
        return false
    }
}

class AppUpdater(private val context: Context) {

    companion object {
        const val VERSION_JSON_URL =
            "https://github.com/seanme91-ai/financial-ml-preprocessing-agent/releases/download/latest-apk/version.json"
        const val DEFAULT_APK_URL =
            "https://github.com/seanme91-ai/financial-ml-preprocessing-agent/releases/download/latest-apk/SeanAnalytics.apk"
    }

    suspend fun fetchLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openFollowingRedirects(VERSION_JSON_URL, timeoutMs = 15_000)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code checking version.json")
                }
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(text)
                ReleaseInfo(
                    versionCode = root.optInt("versionCode", 0),
                    versionName = root.optString("versionName", "latest"),
                    commit = root.optString("commit", ""),
                    builtAt = root.optString("builtAt", ""),
                    apkUrl = root.optString("apkUrl", DEFAULT_APK_URL).ifBlank { DEFAULT_APK_URL },
                    notes = root.optString("notes", "")
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadApk(
        apkUrl: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "SeanAnalytics.apk")
            if (outFile.exists()) outFile.delete()

            val conn = openFollowingRedirects(apkUrl, timeoutMs = 30_000)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code downloading APK")
                }
                val totalBytes = conn.contentLengthLong
                var downloaded = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read = input.read(buffer)
                        while (read >= 0) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, totalBytes)
                            read = input.read(buffer)
                        }
                        output.flush()
                    }
                }
                if (outFile.length() < 100_000L) {
                    throw IllegalStateException("Downloaded APK is unexpectedly small (${outFile.length()} bytes).")
                }
                outFile
            } finally {
                conn.disconnect()
            }
        }
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchApkInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private fun openFollowingRedirects(startUrl: String, timeoutMs: Int): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "SeanAnalytics-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects fetching $startUrl")
    }
}
