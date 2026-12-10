package com.xcluice.dieforwin.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseUpdateInfo(
    val latestVersion: String,
    val title: String,
    val changelog: String,
    val downloadUrl: String
)

object UpdateChecker {
    private const val RELEASES_API = "https://api.github.com/repos/Xcluice/Dieforwin/releases/latest"
    private const val FALLBACK_URL = "https://github.com/Xcluice/Dieforwin/releases/latest"
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var downloading = false

    fun checkForUpdate(currentVersion: String, onResult: (ReleaseUpdateInfo?) -> Unit) {
        Thread {
            try {
                val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Dieforwin-Android")
                }
                if (conn.responseCode != 200) {
                    onResult(null)
                    return@Thread
                }
                val bodyText = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(bodyText)
                val tag = json.optString("tag_name", "").removePrefix("v").trim()
                if (tag.isEmpty() || !isNewerVersion(tag, currentVersion)) {
                    onResult(null)
                    return@Thread
                }

                var apkUrl = json.optString("html_url", FALLBACK_URL)
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            val candidate = asset.optString("browser_download_url", apkUrl)
                            if (candidate.startsWith("https://github.com/")) apkUrl = candidate
                            break
                        }
                    }
                }

                val releaseName = json.optString("name", "Dieforwin v$tag").ifBlank { "Dieforwin v$tag" }
                val notes = json.optString("body", "• Performance and stability improvements.").ifBlank {
                    "• New improvements and fixes for Dieforwin."
                }
                onResult(ReleaseUpdateInfo(tag, releaseName, notes, apkUrl))
            } catch (_: Throwable) {
                onResult(null)
            }
        }.start()
    }

    /**
     * One-tap in-app APK downloader & installer modeled after Xcluice/Xcluice android-app Updater.
     * Follows GitHub release redirects, streams into cacheDir/updates/Dieforwin.apk with progress,
     * and launches Android's PackageInstaller via UpdateFileProvider.
     */
    fun downloadAndInstall(
        ctx: Context,
        url: String,
        onProgress: (fraction: Float, gotBytes: Long, totalBytes: Long) -> Unit,
        onReady: () -> Unit,
        onError: (String) -> Unit
    ) {
        val app = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            mainHandler.post {
                onError("Allow Dieforwin to install updates, then tap UPDATE NOW again.")
            }
            try {
                app.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${app.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {}
            return
        }
        if (downloading) return
        downloading = true
        mainHandler.post { onProgress(0f, 0L, 0L) }

        Thread({
            try {
                val dir = File(app.cacheDir, "updates").apply {
                    mkdirs()
                    listFiles()?.forEach { it.delete() }
                }
                val outFile = File(dir, "Dieforwin.apk")
                val conn = openFollowingRedirects(url)
                val code = conn.responseCode
                if (code !in 200..299) throw RuntimeException("HTTP $code")
                val total = conn.contentLengthLong.coerceAtLeast(0L)
                var got = 0L
                var lastReportMs = 0L
                conn.inputStream.use { ins ->
                    outFile.outputStream().use { os ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            got += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 60L) {
                                lastReportMs = now
                                val frac = if (total > 0L) (got.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else 0.5f
                                val gSnap = got
                                mainHandler.post { onProgress(frac, gSnap, total) }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (!outFile.exists() || outFile.length() < 10_000L) {
                    throw RuntimeException("Incomplete APK download")
                }
                val finalSize = outFile.length()
                mainHandler.post {
                    onProgress(1f, finalSize, finalSize)
                    onReady()
                    installDownloadedApk(app, onError)
                }
            } catch (t: Throwable) {
                mainHandler.post {
                    onError("Download failed (${t.message ?: "network error"}). Check connection and try again.")
                }
            } finally {
                downloading = false
            }
        }, "dfw-apk-updater").start()
    }

    fun installDownloadedApk(ctx: Context, onError: (String) -> Unit) {
        val app = ctx.applicationContext
        val f = File(File(app.cacheDir, "updates"), "Dieforwin.apk")
        if (!f.exists() || f.length() <= 0L) {
            onError("Update file missing. Tap UPDATE NOW again.")
            return
        }
        try {
            val uri = Uri.parse("content://${app.packageName}.fileprovider/updates/Dieforwin.apk")
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            app.startActivity(intent)
        } catch (_: Throwable) {
            onError("Couldn't open installer. Tap INSTALL APK again or use Open in Browser.")
        }
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var current = startUrl
        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12000
                readTimeout = 20000
                setRequestProperty("User-Agent", "Dieforwin-Android")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val loc = conn.getHeaderField("Location") ?: return conn
                conn.disconnect()
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        throw RuntimeException("Too many redirects")
    }
}
