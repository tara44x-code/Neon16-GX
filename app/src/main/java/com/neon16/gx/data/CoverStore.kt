package com.neon16.gx.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Keeps every downloaded picture (box art, title screen, screenshot) on the phone for good,
 * so the library looks the same with no internet. A picture is downloaded once; after that it
 * always comes from files/covers.
 */
object CoverStore {
    private val lock = Mutex()
    private const val MISS_RETRY_MS = 3L * 24 * 3600 * 1000   // try again after 3 days if nothing was found

    private fun dir(context: Context) = File(context.filesDir, "covers").apply { mkdirs() }

    fun file(context: Context, game: Game, art: LibretroUrls.Art): File =
        File(dir(context), "${game.system.name}_${game.crc}_${art.name}.img")

    /** Picture already on the phone (no network), or null. */
    fun cached(context: Context, game: Game, art: LibretroUrls.Art): File? =
        file(context, game, art).takeIf { it.exists() && it.length() > 0 }

    fun urls(game: Game, art: LibretroUrls.Art) = when (art) {
        LibretroUrls.Art.BOX -> game.coverUrls
        LibretroUrls.Art.SNAP -> game.snapUrls
        LibretroUrls.Art.TITLE -> game.titleUrls
    }

    /** Returns the stored picture, downloading it first if needed. Null = none exists / offline. */
    suspend fun get(context: Context, game: Game, art: LibretroUrls.Art): File? = withContext(Dispatchers.IO) {
        cached(context, game, art)?.let { return@withContext it }
        lock.withLock {
            cached(context, game, art)?.let { return@withLock it }
            val target = file(context, game, art)
            val miss = File(target.path + ".miss")
            if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < MISS_RETRY_MS) return@withLock null
            var allMissing = true
            for (url in urls(game, art)) {
                try {
                    val bytes = fetch(url)
                    if (bytes != null && isImage(bytes)) {
                        val tmp = File(target.path + ".tmp")
                        tmp.writeBytes(bytes)
                        if (tmp.renameTo(target)) { miss.delete(); return@withLock target }
                    }
                } catch (e: FileNotFoundException) {
                    // 404: try the next edition
                } catch (e: Exception) {
                    allMissing = false   // network problem: don't remember it as missing
                    break
                }
            }
            if (allMissing) runCatching { miss.writeText("") }
            null
        }
    }

    /** Downloads the box art of every game in the background (called after a folder scan). */
    suspend fun prefetch(context: Context, games: List<Game>) {
        for (g in games) {
            if (cached(context, g, LibretroUrls.Art.BOX) == null) runCatching { get(context, g, LibretroUrls.Art.BOX) }
        }
    }

    private fun fetch(url: String): ByteArray? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Neon16-GX")
        }
        try {
            return when (conn.responseCode) {
                200 -> conn.inputStream.use { it.readBytes() }
                404, 403, 410 -> throw FileNotFoundException(url)
                else -> throw java.io.IOException("HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun isImage(b: ByteArray): Boolean = b.size > 64 && (
        (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()) ||            // PNG
            (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) ||            // JPEG
            (b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte())       // WebP
        )
}
