package com.neon16.gx.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.neon16.gx.core.ConsoleSystem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class Game(
    /** SHA-1 of the ROM contents; stable across devices so server saves line up. */
    val id: String,
    val title: String,
    val system: ConsoleSystem,
    val path: String,
    val favorite: Boolean = false,
    val lastPlayed: Long = 0L,
    val playCount: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
) {
    val extension: String get() = path.substringAfterLast('.', "")
    val file: File get() = File(path)

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("system", system.id).put("path", path)
        .put("favorite", favorite).put("lastPlayed", lastPlayed).put("playCount", playCount).put("addedAt", addedAt)

    companion object {
        fun fromJson(o: JSONObject): Game? {
            val system = ConsoleSystem.fromId(o.optString("system")) ?: return null
            return Game(
                id = o.getString("id"),
                title = o.optString("title"),
                system = system,
                path = o.getString("path"),
                favorite = o.optBoolean("favorite"),
                lastPlayed = o.optLong("lastPlayed"),
                playCount = o.optInt("playCount"),
                addedAt = o.optLong("addedAt"),
            )
        }
    }
}

/**
 * ROM library. ROMs are copied into app-private storage on import so the emulator always has a real
 * file path and the game survives the original file being moved or its permission being revoked.
 */
class GameLibrary(private val context: Context) {
    private val romDir = File(context.filesDir, "roms").apply { mkdirs() }
    private val indexFile = File(context.filesDir, "library.json")

    @Synchronized
    fun all(): List<Game> = runCatching {
        if (!indexFile.exists()) return emptyList()
        val arr = JSONArray(indexFile.readText())
        (0 until arr.length()).mapNotNull { Game.fromJson(arr.getJSONObject(it)) }.filter { it.file.exists() }
    }.getOrDefault(emptyList())

    fun get(id: String): Game? = all().firstOrNull { it.id == id }

    @Synchronized
    private fun write(games: List<Game>) {
        val arr = JSONArray()
        games.forEach { arr.put(it.toJson()) }
        val tmp = File(indexFile.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(indexFile)
    }

    @Synchronized
    fun upsert(game: Game) {
        val list = all().filterNot { it.id == game.id } + game
        write(list)
    }

    @Synchronized
    fun update(id: String, change: (Game) -> Game) {
        write(all().map { if (it.id == id) change(it) else it })
    }

    @Synchronized
    fun remove(game: Game, deleteFiles: Boolean = true) {
        write(all().filterNot { it.id == game.id })
        if (deleteFiles) {
            game.file.delete()
            Storage.stateDir(context, game.id).deleteRecursively()
            Storage.sramFile(context, game.id).delete()
        }
    }

    fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "game"

    /** Import a ROM from a document picker Uri. Accepts plain ROMs and .zip archives containing one. */
    fun importUri(uri: Uri): Result<Game> = runCatching {
        val name = displayName(uri)
        val input = context.contentResolver.openInputStream(uri) ?: error("تعذر فتح الملف")
        input.use { importStream(it, name) }
    }

    /** Import from an already-downloaded file (server downloads). The source file is moved/consumed. */
    fun importFile(file: File, name: String): Result<Game> = runCatching {
        file.inputStream().use { importStream(it, name) }.also { file.delete() }
    }

    private fun importStream(input: InputStream, name: String): Game {
        if (name.lowercase().endsWith(".zip")) {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val entryName = entry.name.substringAfterLast('/')
                    if (!entry.isDirectory && ConsoleSystem.fromExtension(entryName.substringAfterLast('.', "")) != null) {
                        return storeRom(zip, entryName)
                    }
                }
            }
            error("لا يحتوي ملف ZIP على لعبة مدعومة")
        }
        return storeRom(input, name)
    }

    private fun storeRom(input: InputStream, name: String): Game {
        val ext = name.substringAfterLast('.', "").lowercase()
        val system = ConsoleSystem.fromExtension(ext) ?: error("صيغة غير مدعومة: .$ext")
        val tmp = File.createTempFile("import", ".$ext", context.cacheDir)
        val digest = MessageDigest.getInstance("SHA-1")
        tmp.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
                out.write(buf, 0, n)
            }
        }
        if (tmp.length() == 0L) { tmp.delete(); error("الملف فارغ") }
        val id = digest.digest().joinToString("") { "%02x".format(it) }
        val dest = File(romDir, "$id.$ext")
        if (!dest.exists()) tmp.copyTo(dest, overwrite = true)
        tmp.delete()
        val existing = get(id)
        val game = existing?.copy(path = dest.absolutePath) ?: Game(
            id = id,
            title = cleanTitle(name),
            system = system,
            path = dest.absolutePath,
        )
        upsert(game)
        return game
    }

    /** One-time migration of the old "games" list (content Uris) kept in SharedPreferences. */
    fun migrateLegacy() {
        val prefs = context.getSharedPreferences("neon", Context.MODE_PRIVATE)
        val legacy = prefs.getString("games", null) ?: return
        runCatching {
            val arr = JSONArray(legacy)
            for (i in 0 until arr.length()) importUri(Uri.parse(arr.getString(i)))
        }
        prefs.edit().remove("games").apply()
    }

    companion object {
        fun cleanTitle(fileName: String): String = fileName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace(Regex("\\s*[\\[(][^\\])]*[\\])]"), "")
            .trim()
            .ifEmpty { fileName }
    }
}

object Storage {
    fun stateDir(context: Context, gameId: String) = File(context.filesDir, "states/$gameId").apply { mkdirs() }
    fun stateFile(context: Context, gameId: String, slot: Int) = File(stateDir(context, gameId), "slot$slot.state")
    fun sramFile(context: Context, gameId: String) = File(context.filesDir, "saves").apply { mkdirs() }.let { File(it, "$gameId.srm") }
    fun systemDir(context: Context) = File(context.filesDir, "system").apply { mkdirs() }
    fun cheatsFile(context: Context, gameId: String) = File(context.filesDir, "cheats").apply { mkdirs() }.let { File(it, "$gameId.json") }
}
