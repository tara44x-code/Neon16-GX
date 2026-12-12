package com.neon16.gx.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import com.neon16.gx.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Online updates from the project's GitHub Releases (published by CI on every push to main).
 * Tags are v2.0.<build>; versionCode = 200 + <build>, so a newer tag means a newer app.
 */
object Updater {
    data class Release(val tag: String, val versionCode: Int, val notes: String, val apkUrl: String, val size: Long)

    private fun get(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "Neon16-GX/${BuildConfig.VERSION_NAME}")
        setRequestProperty("Accept", "application/vnd.github+json")
    }

    /** The newest release if it is newer than this app, else null. Blocking. */
    fun check(): Release? {
        val c = get("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        try {
            if (c.responseCode == 404) return null   // no release yet (or the repository is private)
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = o.optString("tag_name")
            val build = tag.substringAfterLast('.').toIntOrNull() ?: return null
            val code = 200 + build
            if (code <= BuildConfig.VERSION_CODE) return null
            val assets = o.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            return Release(tag, code, o.optString("body"), apk.getString("browser_download_url"), apk.optLong("size", -1))
        } finally {
            c.disconnect()
        }
    }

    /** Downloads the APK into the app cache. Blocking. */
    fun download(context: Context, r: Release, progress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "Neon16-GX-${r.tag}.apk")
        val c = get(r.apkUrl)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(128 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        o.write(buf, 0, n); read += n
                        if (total > 0) progress((read.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        return out
    }

    /** Android must allow this app to install apps first (one-time switch in system settings). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Opens Android's installer for the downloaded APK. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
