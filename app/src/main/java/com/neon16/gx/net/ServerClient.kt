package com.neon16.gx.net

import com.neon16.gx.data.GameSystem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class ServerInfo(val name: String, val motd: String, val version: String)

data class RemoteGame(
    val id: String,
    val title: String,
    val system: GameSystem,
    val url: String,
    val fileName: String,
    val size: Long,
    val description: String,
)

data class RemoteSave(val slot: String, val size: Long, val updatedAt: Long)

/**
 * Client for the user's own Neon16 server. The full contract is in docs/SERVER_API.md and a
 * reference implementation lives in server/server.js.
 *
 * All calls are blocking; run them on Dispatchers.IO.
 */
class ServerClient(baseUrl: String, private val token: String) {
    private val base = normalize(baseUrl)

    init {
        require(base.isNotEmpty()) { "لم يتم ضبط رابط السيرفر" }
    }

    fun status(): ServerInfo {
        val o = JSONObject(getText("/api/status"))
        return ServerInfo(o.optString("name", "Neon16 Server"), o.optString("motd"), o.optString("version"))
    }

    fun games(): List<RemoteGame> {
        val body = getText("/api/games")
        val arr = if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body).optJSONArray("games") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val url = resolve(o.optString("url"))
            val fileName = o.optString("file").ifEmpty { url.substringAfterLast('/').substringBefore('?') }
            val ext = fileName.substringAfterLast('.', "")
            val system = systemFromId(o.optString("system"), ext)
                ?: GameSystem.fromExtension(ext)
                ?: return@mapNotNull null
            RemoteGame(
                id = o.optString("id", fileName),
                title = o.optString("title", fileName),
                system = system,
                url = url,
                fileName = fileName,
                size = o.optLong("size", -1),
                description = o.optString("description"),
            )
        }
    }

    /** Downloads [game] into [dest]; [progress] gets 0..1 (or -1 when size is unknown). */
    fun download(game: RemoteGame, dest: File, progress: (Float) -> Unit) {
        val conn = open(game.url, "GET")
        try {
            check(conn)
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: game.size
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        progress(if (total > 0) read.toFloat() / total else -1f)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    fun listSaves(gameId: String): List<RemoteSave> {
        val arr = JSONArray(getText("/api/saves/${enc(gameId)}"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            RemoteSave(o.optString("slot"), o.optLong("size"), o.optLong("updatedAt"))
        }
    }

    fun uploadSave(gameId: String, slot: String, data: ByteArray) {
        val conn = open(resolve("/api/saves/${enc(gameId)}/${enc(slot)}"), "PUT")
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setFixedLengthStreamingMode(data.size)
            conn.outputStream.use { it.write(data) }
            check(conn)
        } finally {
            conn.disconnect()
        }
    }

    fun downloadSave(gameId: String, slot: String): ByteArray {
        val conn = open(resolve("/api/saves/${enc(gameId)}/${enc(slot)}"), "GET")
        try {
            check(conn)
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun getText(path: String): String {
        val conn = open(resolve(path), "GET")
        try {
            check(conn)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String, method: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 8000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "Neon16-GX")
        conn.setRequestProperty("Accept", "application/json, */*")
        if (token.isNotEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        return conn
    }

    private fun check(conn: HttpURLConnection) {
        val code = conn.responseCode
        if (code !in 200..299) {
            val msg = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty().take(200)
            throw IOException(
                when (code) {
                    401, 403 -> "السيرفر رفض الدخول (رمز الدخول غير صحيح)"
                    404 -> "غير موجود على السيرفر (404)"
                    else -> "خطأ من السيرفر HTTP $code $msg"
                }
            )
        }
    }

    private fun resolve(pathOrUrl: String): String = when {
        pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://") -> pathOrUrl
        pathOrUrl.startsWith("/") -> base + pathOrUrl
        else -> "$base/$pathOrUrl"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        /** "snes" / "nes" / "fds" / "sega" (guessed further from the extension) / "genesis" / "sms" / "gg" / "sg" or an enum name. */
        fun systemFromId(id: String?, ext: String): GameSystem? {
            val v = id?.trim()?.lowercase().orEmpty()
            if (v.isEmpty()) return null
            return when (v) {
                "snes", "sfc" -> GameSystem.SNES
                "nes", "famicom" -> GameSystem.NES
                "fds" -> GameSystem.FDS
                "genesis", "megadrive", "md" -> GameSystem.GENESIS
                "32x", "sega32x" -> GameSystem.SEGA_32X
                "segacd", "megacd", "scd" -> GameSystem.SEGA_CD
                "neogeo", "neo", "fbneo" -> GameSystem.NEO_GEO
                "sms", "mastersystem" -> GameSystem.MASTER_SYSTEM
                "gg", "gamegear" -> GameSystem.GAME_GEAR
                "sg", "sg1000" -> GameSystem.SG1000
                "sega" -> GameSystem.fromExtension(ext)?.takeIf { it.family == com.neon16.gx.data.Family.SEGA } ?: GameSystem.GENESIS
                else -> GameSystem.entries.firstOrNull { it.name.equals(v, true) }
            }
        }

        fun normalize(url: String): String {
            val u = url.trim().trimEnd('/')
            if (u.isEmpty()) return ""
            return if (u.startsWith("http://") || u.startsWith("https://")) u else "http://$u"
        }
    }
}
