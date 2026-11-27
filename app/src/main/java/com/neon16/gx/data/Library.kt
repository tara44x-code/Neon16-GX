package com.neon16.gx.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipInputStream

data class Game(
    val uri: String,          // SAF document uri of the file (or archive)
    val fileName: String,
    val innerName: String?,   // ROM name inside a .zip, if any
    val system: GameSystem,
    val crc: String,
    val dbName: String?,      // official No-Intro name, if identified
    val lastPlayed: Long = 0L,
    val headerName: String? = null, // name stored inside the cartridge header
    val favorite: Boolean = false,
    val playCount: Int = 0,
    val addedAt: Long = 0L,
) {
    /** File name without extension / tags, e.g. "Earthworm Jim (U) [!].bin" -> "Earthworm Jim" */
    val fileTitle: String get() = TitleMatch.base(innerName ?: fileName)

    val title: String get() = dbName ?: fileTitle
    val romExtension: String get() = (innerName ?: fileName).substringAfterLast('.').lowercase()
    val coverUrls: List<String> get() = LibretroUrls.coverCandidates(system, dbName, headerName ?: fileTitle)
    val snapUrls: List<String> get() = LibretroUrls.coverCandidates(system, dbName, headerName ?: fileTitle, LibretroUrls.Art.SNAP)
    val titleUrls: List<String> get() = LibretroUrls.coverCandidates(system, dbName, headerName ?: fileTitle, LibretroUrls.Art.TITLE)

    /** Files downloaded from the user's server live inside the app (file:// uri). */
    val isLocal: Boolean get() = uri.startsWith("file:")

    fun toJson() = JSONObject().apply {
        put("uri", uri); put("fileName", fileName); put("innerName", innerName ?: "")
        put("system", system.name); put("crc", crc); put("dbName", dbName ?: "")
        put("lastPlayed", lastPlayed); put("headerName", headerName ?: "")
        put("favorite", favorite); put("playCount", playCount); put("addedAt", addedAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Game(
            uri = o.getString("uri"),
            fileName = o.getString("fileName"),
            innerName = o.optString("innerName").ifEmpty { null },
            system = GameSystem.parse(o.getString("system")) ?: error("unknown system"),
            crc = o.getString("crc"),
            dbName = o.optString("dbName").ifEmpty { null },
            lastPlayed = o.optLong("lastPlayed"),
            headerName = o.optString("headerName").ifEmpty { null },
            favorite = o.optBoolean("favorite"),
            playCount = o.optInt("playCount"),
            addedAt = o.optLong("addedAt"),
        )
    }
}

class LibraryRepository(private val context: Context) {
    private val file = File(context.filesDir, "library.json")
    private val db = GameDatabase(context)

    @Synchronized
    fun load(): List<Game> = runCatching {
        val arr = JSONArray(file.readText())
        (0 until arr.length()).mapNotNull { runCatching { Game.fromJson(arr.getJSONObject(it)) }.getOrNull() }
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(games: List<Game>) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONArray().apply { games.forEach { put(it.toJson()) } }.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    @Synchronized
    fun update(uri: String, change: (Game) -> Game) = save(load().map { if (it.uri == uri) change(it) else it })

    fun markPlayed(game: Game) =
        update(game.uri) { it.copy(lastPlayed = System.currentTimeMillis(), playCount = it.playCount + 1) }

    /** Removes a game from the library; files inside the app (server downloads) are deleted too. */
    fun remove(game: Game) {
        save(load().filterNot { it.uri == game.uri })
        if (game.isLocal) Uri.parse(game.uri).path?.let { File(it).delete() }
    }

    /** Adds single files picked by the user (document picker). */
    suspend fun addFiles(uris: List<Uri>): List<Game> = withContext(Dispatchers.IO) {
        val known = load()
        val added = uris.mapNotNull { u ->
            val name = DocumentFile.fromSingleUri(context, u)?.name ?: u.lastPathSegment ?: return@mapNotNull null
            val ext = name.substringAfterLast('.', "").lowercase()
            runCatching { identify(u, name, ext) }.getOrNull()?.copy(addedAt = System.currentTimeMillis())
        }
        val result = (known.filterNot { k -> added.any { it.uri == k.uri } } + added).sortedBy { it.title.lowercase() }
        save(result)
        added
    }

    /** Adds a ROM file stored inside the app (downloaded from the server). */
    suspend fun addLocal(file: File, displayName: String): Game? = withContext(Dispatchers.IO) {
        val uri = Uri.fromFile(file)
        val ext = file.name.substringAfterLast('.', "").lowercase()
        val g = runCatching { identify(uri, file.name, ext) }.getOrNull()?.copy(addedAt = System.currentTimeMillis())
            ?: return@withContext null
        val named = if (g.dbName == null) g.copy(headerName = displayName) else g
        save((load().filterNot { it.uri == named.uri } + named).sortedBy { it.title.lowercase() })
        named
    }

    /** Recursively scans a SAF folder. Already-known files are reused, so rescans are fast. */
    suspend fun scan(treeUri: Uri, reidentify: Boolean = true, onProgress: (String) -> Unit): List<Game> = withContext(Dispatchers.IO) {
        val known = load().associateBy { it.uri }
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext known.values.toList()
        val found = mutableListOf<Game>()

        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 6) return
            for (f in dir.listFiles()) {
                if (f.isDirectory) { walk(f, depth + 1); continue }
                val name = f.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in GameSystem.allExtensions && ext !in GameSystem.archiveExtensions) continue
                val uri = f.uri.toString()
                val cached = known[uri]
                if (cached != null && (cached.dbName != null || !reidentify)) { found += cached; continue }
                onProgress(name)
                runCatching { identify(f.uri, name, ext) }.getOrNull()?.let {
                    found += it.copy(
                        lastPlayed = cached?.lastPlayed ?: 0L, favorite = cached?.favorite ?: false,
                        playCount = cached?.playCount ?: 0, addedAt = cached?.addedAt ?: System.currentTimeMillis(),
                    )
                }
            }
        }
        walk(root, 0)

        // Keep games from other folders the user added earlier.
        val otherFolders = known.values.filter { g -> found.none { it.uri == g.uri } && !g.uri.startsWith(treeUriPrefix(treeUri)) }
        val result = (found + otherFolders).sortedBy { it.title.lowercase() }
        save(result)
        result
    }

    private fun treeUriPrefix(treeUri: Uri) = "$treeUri/document/"

    private fun identify(uri: Uri, name: String, ext: String): Game? {
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { stream ->
            if (ext == "zip") {
                ZipInputStream(stream).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: return null
                        val innerExt = e.name.substringAfterLast('.', "").lowercase()
                        val system = GameSystem.fromExtension(innerExt) ?: continue
                        val inner = e.name.substringAfterLast('/')
                        return build(uri, name, inner, system, zip)
                    }
                }
            }
            val system = GameSystem.fromExtension(ext) ?: return null
            return build(uri, name, null, system, stream)
        }
    }

    private fun build(uri: Uri, fileName: String, inner: String?, system: GameSystem, stream: InputStream): Game {
        val (crc, altCrc, head) = crcAndHeader(system, stream)
        val header = RomHeader.parse(system, head)
        val shownName = inner ?: fileName
        val hints = listOfNotNull(TitleMatch.base(shownName), header?.name)
        val tags = TitleMatch.tags(shownName)
        val dbName = altCrc?.let { db.identify(system, it, null, emptyList(), tags) }
            ?: db.identify(system, crc, header?.serial, hints, tags)
        return Game(uri.toString(), fileName, inner, system, crc, dbName, headerName = header?.name)
    }

    /**
     * CRC32 of the whole file, the CRC without a copier/iNES header (No-Intro DATs list headerless
     * ROMs: 16-byte iNES header on NES, 512-byte copier header on some SNES dumps), and the first
     * 512 bytes (cartridge header).
     */
    private fun crcAndHeader(system: GameSystem, stream: InputStream): Triple<String, String?, ByteArray> {
        val crc = CRC32(); val buf = ByteArray(64 * 1024)
        val head = java.io.ByteArrayOutputStream(512)
        val c16 = CRC32(); val c512 = CRC32()
        var pos = 0L
        while (true) {
            val n = stream.read(buf); if (n < 0) break
            crc.update(buf, 0, n)
            if (head.size() < 512) head.write(buf, 0, minOf(n, 512 - head.size()))
            if (pos + n > 16) { val off = maxOf(0L, 16 - pos).toInt(); c16.update(buf, off, n - off) }
            if (pos + n > 512) { val off = maxOf(0L, 512 - pos).toInt(); c512.update(buf, off, n - off) }
            pos += n
        }
        val h = head.toByteArray()
        val alt = when {
            system.core == Core.FCEUMM && h.size >= 4 && h[0] == 'N'.code.toByte() && h[1] == 'E'.code.toByte() &&
                h[2] == 'S'.code.toByte() && h[3] == 0x1A.toByte() -> c16.value
            system == GameSystem.SNES && pos % 1024 == 512L -> c512.value
            else -> null
        }
        return Triple("%08X".format(crc.value), alt?.let { "%08X".format(it) }, h)
    }

    /** Copies (or extracts) the ROM to a cache file the core can open by path. */
    suspend fun prepareRom(game: Game): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "roms").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // keep only the current game
        val out = File(dir, "${game.crc}.${game.romExtension}")
        val input = context.contentResolver.openInputStream(Uri.parse(game.uri))
            ?: error("Cannot open ${game.fileName}")
        input.use { stream ->
            if (game.innerName != null) {
                ZipInputStream(stream).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: error("ROM not found in archive")
                        if (e.name.substringAfterLast('/') == game.innerName) {
                            out.outputStream().use { zip.copyTo(it) }; break
                        }
                    }
                }
            } else {
                out.outputStream().use { stream.copyTo(it) }
            }
        }
        out
    }
}
