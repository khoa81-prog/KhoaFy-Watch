package com.khoa.khoafywatch.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.khoa.khoafywatch.player.WatchCacheManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class WatchUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val apkDownloadUrl: String?,
    val hasUpdate: Boolean
)

object WatchUpdater {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/khoa81-prog/KhoaFy-Watch/releases/latest"

    fun getCurrentVersionName(context: Context): String {
        return runCatching {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pInfo.versionName ?: "1.0.3"
        }.getOrDefault("1.0.3")
    }

    suspend fun checkLatestRelease(context: Context): Result<WatchUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val current = getCurrentVersionName(context)
            val req = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "KhoaFyWatch/$current (Android)")
                .build()

            val body = WatchCacheManager.sharedOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw Exception("GitHub HTTP ${resp.code}")
                }
                resp.body?.string() ?: throw Exception("Phản hồi rỗng từ GitHub")
            }

            val root = JSONObject(body)
            val tagName = root.optString("tag_name", "").trim()
            val cleanLatest = tagName.removePrefix("v").removePrefix("V").ifBlank { current }

            var apkUrl: String? = null
            val assets = root.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                        break
                    }
                }
            }

            WatchUpdateInfo(
                currentVersion = current,
                latestVersion = cleanLatest,
                apkDownloadUrl = apkUrl,
                hasUpdate = isNewerVersion(cleanLatest, current)
            )
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "KhoaFy-Watch-update.apk")
            if (apkFile.exists()) apkFile.delete()

            val req = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "KhoaFyWatch-Updater")
                .build()

            WatchCacheManager.sharedOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw Exception("Tải thất bại: HTTP ${resp.code}")
                }
                val body = resp.body ?: throw Exception("Tệp APK rỗng")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0) {
                                val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
            }

            onProgress(100)
            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(installIntent)
                } catch (_: ActivityNotFoundException) {
                    throw Exception("Trình cài đặt đang bị tắt (packageinstaller). Hãy bật lại hoặc cài qua Bugjaeger.")
                }
            }
        }
    }

    private fun isNewerVersion(latest: String, current: String): Boolean {
        val lParts = latest.split(".").mapNotNull { it.filter { ch -> ch.isDigit() }.toIntOrNull() }
        val cParts = current.split(".").mapNotNull { it.filter { ch -> ch.isDigit() }.toIntOrNull() }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }
}
