package com.seananalytics.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.seananalytics.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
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
        if (versionCode == BuildConfig.VERSION_CODE &&
            commit.isNotBlank() &&
            BuildConfig.GIT_COMMIT != "local" &&
            commit != BuildConfig.GIT_COMMIT
        ) {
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
            val baseDir = context.externalCacheDir ?: context.cacheDir
            val updatesDir = File(baseDir, "updates").apply { mkdirs() }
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
                        var lastEmit = 0L
                        var read = input.read(buffer)
                        while (read >= 0) {
                            coroutineContext.ensureActive()
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded - lastEmit >= 128 * 1024 || (totalBytes > 0 && downloaded >= totalBytes)) {
                                lastEmit = downloaded
                                onProgress(downloaded, totalBytes)
                            }
                            read = input.read(buffer)
                        }
                        onProgress(downloaded, totalBytes)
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

    fun openApkInBrowser(apkUrl: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * Stream the APK directly into Android's official PackageInstaller session.
     * Avoids OEM FileProvider cache-URI permission failures and reports exact status via InstallResultReceiver.
     */
    suspend fun installViaPackageInstaller(apkFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apkFile.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }

            val sessionId = packageInstaller.createSession(params)
            val session = packageInstaller.openSession(sessionId)
            try {
                session.openWrite("SeanAnalytics.apk", 0, apkFile.length()).use { out ->
                    FileInputStream(apkFile).use { input ->
                        val buffer = ByteArray(32 * 1024)
                        var read = input.read(buffer)
                        while (read >= 0) {
                            out.write(buffer, 0, read)
                            read = input.read(buffer)
                        }
                    }
                    session.fsync(out)
                }

                // Explicit BroadcastReceiver intent required for FLAG_MUTABLE on Android 14+
                val callbackIntent = Intent(context, InstallResultReceiver::class.java)
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    flags
                )
                session.commit(pendingIntent.intentSender)
            } catch (err: Throwable) {
                runCatching { session.abandon() }
                throw err
            } finally {
                runCatching { session.close() }
            }
        }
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
                val nextUrl = URL(URL(currentUrl), loc)
                if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                    throw IllegalStateException("Refusing non-HTTPS redirect to ${nextUrl.protocol}")
                }
                currentUrl = nextUrl.toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects fetching $startUrl")
    }
}
