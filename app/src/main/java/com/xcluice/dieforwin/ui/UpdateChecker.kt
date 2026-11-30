package com.xcluice.dieforwin.ui

import org.json.JSONObject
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
                if (tag.isEmpty() || !isNewer(tag, currentVersion)) {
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
                            apkUrl = asset.optString("browser_download_url", apkUrl)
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

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").mapNotNull { it.toIntOrNull() }
        val l = local.split(".").mapNotNull { it.toIntOrNull() }
        val n = maxOf(r.size, l.size)
        for (i in 0 until n) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv > lv) return true
            if (rv < lv) return false
        }
        return false
    }
}
