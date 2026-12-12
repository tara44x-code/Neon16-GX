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
    /** Extra files the game needs next to it (Sega CD .cue -> its .bin tracks): name -> uri. */
    val extras: Map<String, String> = emptyMap(),
    /** Neo Geo: FinalBurn Neo set name (mslug), whatever the file is called. */
    val setName: String? = null,
) {
    /** File name without extension / tags, e.g. "Earthworm Jim (U) [!].bin" -> "Earthworm Jim" */
    val fileTitle: String get() = TitleMatch.base(innerName ?: fileName)

    val title: String get() = dbName ?: fileTitle
    val romExtension: String get() = (innerName ?: fileName).substringAfterLast('.').lowercase()
    val coverUrls: List<String> get() = LibretroUrls.coverCandidates(system, dbName, headerName ?: fileTitle)
    val snapUrls: List<String> get() = LibretroUrls.coverCandidates(system, dbName, headerName ?: fileTitle, LibretroUrls.Art.SNAP)
    val titleUrls: List<String> get() = LibretroUrls.coverCandidates(system, dbName, headerName ?: fileTitle, LibretroUrls.Art.TITLE)

    /** A BIOS that ended up in the games folder ("[BIOS] Sega CD (USA)", neogeo.zip) is not a game. */
    val isBios: Boolean get() = dbName?.startsWith("[BIOS]") == true || setName == "neogeo"

    /** Files downloaded from the user's server live inside the app (file:// uri). */
    val isLocal: Boolean get() = uri.startsWith("file:")

    fun toJson() = JSONObject().apply {
        put("uri", uri); put("fileName", fileName); put("innerName", innerName ?: "")
        put("system", system.name); put("crc", crc); put("dbName", dbName ?: "")
        put("lastPlayed", lastPlayed); put("headerName", headerName ?: "")
        put("favorite", favorite); put("playCount", playCount); put("addedAt", addedAt)
        setName?.let { put("setName", it) }
        if (extras.isNotEmpty()) put("extras", JSONObject().apply { extras.forEach { (k, v) -> put(k, v) } })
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
            setName = o.optString("setName").ifEmpty { null },
            extras = o.optJSONObject("extras")?.let { e -> e.keys().asSequence().associateWith { e.getString(it) } } ?: emptyMap(),
        )
    }
}

class LibraryRepository(private val context: Context) {
    companion object {
        /** Raise when identification changes so existing libraries are re-checked. */
        const val LIBRARY_VERSION = 3
    }

    private val file = File(context.filesDir, "library.json")
    private val db = GameDatabase(context)

    @Synchronized
    fun load(): List<Game> = runCatching {
        val arr = JSONArray(file.readText())
        (0 until arr.length()).mapNotNull { runCatching { Game.fromJson(arr.getJSONObject(it)) }.getOrNull() }
            .filterNot { it.isBios }
            .let(::dedupe)
    }.getOrDefault(emptyList())

    /** The same game found twice (two folders, zip + plain file): keep one, the one already played. */
    private fun dedupe(games: List<Game>): List<Game> = games
        .sortedWith(compareByDescending<Game> { it.lastPlayed }.thenByDescending { it.favorite })
        .distinctBy { "${it.system.name}:${it.crc}" }
        .distinctBy { g -> g.dbName?.let { "${g.system.name}:$it" } ?: g.uri }
        .sortedBy { it.title.lowercase() }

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
        val named = uris.mapNotNull { u ->
            (DocumentFile.fromSingleUri(context, u)?.name ?: u.lastPathSegment)?.let { it to u }
        }
        // A .cue picked together with its .bin tracks becomes one Sega CD game.
        val byName = named.associate { it.first.lowercase() to it.second }
        val cueTracks = named.filter { it.first.lowercase().endsWith(".cue") }.associate { (_, u) ->
            u.toString() to runCatching { cueFiles(u) }.getOrDefault(emptyList())
                .mapNotNull { t -> byName[t.lowercase()]?.let { t to it.toString() } }.toMap()
        }
        val trackNames = cueTracks.values.flatMap { it.keys }.map { it.lowercase() }.toSet()
        val added = named.mapNotNull { (name, u) ->
            if (name.lowercase() in trackNames) return@mapNotNull null
            if (BiosStore.looksLikeBios(name)) { runCatching { BiosStore.import(context, u, name) }; return@mapNotNull null }
            val ext = name.substringAfterLast('.', "").lowercase()
            runCatching { identify(u, name, ext, cueTracks[u.toString()].orEmpty()) }.getOrNull()
                ?.takeUnless { g -> g.isBios.also { b -> if (b) runCatching { BiosStore.import(context, u, name) } } }
                ?.copy(addedAt = System.currentTimeMillis())
        }
        val result = dedupe(known.filterNot { k -> added.any { it.uri == k.uri } } + added)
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

    /**
     * Adds a downloaded file. A zip holding several games (a shared folder from Dropbox, a pack)
     * is unpacked into separate games; BIOS files inside are installed as BIOS.
     */
    suspend fun addDownloaded(file: File, displayName: String): List<Game> = withContext(Dispatchers.IO) {
        if (BiosStore.looksLikeBios(file.name)) {
            runCatching { BiosStore.importBytes(context, file.readBytes(), file.name) }
            file.delete()
            return@withContext emptyList()
        }
        if (!file.name.lowercase().endsWith(".zip")) return@withContext listOfNotNull(addLocal(file, displayName))
        val entries = runCatching {
            java.util.zip.ZipFile(file).use { z -> z.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList() }
        }.getOrDefault(emptyList())
        val leaf = entries.map { it.substringAfterLast('/') }
        val neoGeo = leaf.any { NeoGeo.looksLikeRomPart(it) } || NeoGeo.isKnownSet(context, file.name)
        val games = leaf.filter { n ->
            val ext = n.substringAfterLast('.', "").lowercase()
            ext in GameSystem.allExtensions || ext == "zip" || BiosStore.looksLikeBios(n)
        }
        if (neoGeo || games.size <= 1) return@withContext listOfNotNull(addLocal(file, displayName))
        // A pack: unpack every game next to the others, then add each one.
        val dir = file.parentFile!!
        val added = mutableListOf<Game>()
        java.util.zip.ZipFile(file).use { z ->
            for (e in z.entries().asSequence().filter { !it.isDirectory }) {
                val name = e.name.substringAfterLast('/').replace(Regex("""[\\/:*?"<>|]"""), "_")
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in GameSystem.allExtensions && ext != "zip" && !BiosStore.looksLikeBios(name)) continue
                val out = File(dir, name)
                z.getInputStream(e).use { input -> out.outputStream().use { input.copyTo(it) } }
                if (BiosStore.looksLikeBios(name)) {
                    runCatching { BiosStore.importBytes(context, out.readBytes(), name) }
                    out.delete()
                    continue
                }
                addLocal(out, TitleMatch.base(name))?.let { added += it } ?: out.delete()
            }
        }
        file.delete()
        added
    }

    /** Recursively scans a SAF folder. Already-known files are reused, so rescans are fast. */
    suspend fun scan(treeUri: Uri, reidentify: Boolean = true, onProgress: (String) -> Unit): List<Game> = withContext(Dispatchers.IO) {
        val known = load().associateBy { it.uri }
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext known.values.toList()
        // After an app update that identifies games better, every file is checked again once.
        val marker = File(context.filesDir, "library_v$LIBRARY_VERSION")
        val recheckAll = !marker.exists()
        val found = mutableListOf<Game>()

        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 6) return
            val files = dir.listFiles()
            // Sega CD: a .cue lists its .bin tracks; those tracks are part of the disc, not Mega Drive games.
            val byName = files.filter { it.isFile }.associateBy { it.name.orEmpty() }
            val cueTracks = mutableMapOf<String, Map<String, String>>()
            files.filter { it.name.orEmpty().lowercase().endsWith(".cue") }.forEach { cue ->
                val tracks = runCatching { cueFiles(cue.uri) }.getOrDefault(emptyList())
                cueTracks[cue.uri.toString()] = tracks.mapNotNull { t ->
                    val f = byName[t] ?: byName.entries.firstOrNull { it.key.equals(t, true) }?.value
                    f?.let { t to it.uri.toString() }
                }.toMap()
            }
            val trackNames = cueTracks.values.flatMap { it.keys }.map { it.lowercase() }.toSet()
            for (f in files) {
                if (f.isDirectory) { walk(f, depth + 1); continue }
                val name = f.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in GameSystem.allExtensions && ext !in GameSystem.archiveExtensions) continue
                if (name.lowercase() in trackNames) continue
                if (BiosStore.looksLikeBios(name)) {
                    // BIOS found in the games folder: install it once, don't list it as a game.
                    val already = BiosFile.entries.any { it.fileName.equals(name, true) && BiosStore.isPresent(context, it) }
                    if (!already) runCatching { BiosStore.import(context, f.uri, name) }
                    continue
                }
                val uri = f.uri.toString()
                val cached = known[uri]
                if (cached != null && !recheckAll && (cached.dbName != null || !reidentify)) { found += cached; continue }
                onProgress(name)
                runCatching { identify(f.uri, name, ext, cueTracks[uri].orEmpty()) }.getOrNull()?.let {
                    if (it.isBios) { runCatching { BiosStore.import(context, f.uri, name) }; return@let }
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
        val result = dedupe(found + otherFolders)
        save(result)
        runCatching { marker.writeText("") }
        result
    }

    private fun treeUriPrefix(treeUri: Uri) = "$treeUri/document/"

    private fun identify(uri: Uri, name: String, ext: String, extras: Map<String, String> = emptyMap()): Game? {
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { stream ->
            if (ext == "zip") {
                var neoGeo = NeoGeo.isKnownSet(context, name)
                ZipInputStream(stream).use { zip ->
                    var seen = 0
                    while (seen < 16) {
                        val e = zip.nextEntry ?: break
                        seen++
                        val entry = e.name.substringAfterLast('/')
                        if (NeoGeo.looksLikeRomPart(entry)) { neoGeo = true; break }
                        val innerExt = entry.substringAfterLast('.', "").lowercase()
                        val system = GameSystem.fromExtension(innerExt) ?: continue
                        if (system.isDisc || system == GameSystem.NEO_GEO) continue
                        return build(uri, name, entry, system, zip)
                    }
                }
                if (!neoGeo) return null
                // Neo Geo romset: FinalBurn Neo loads it by its short name (mslug.zip).
                return context.contentResolver.openInputStream(uri)?.use { build(uri, name, null, GameSystem.NEO_GEO, it) }
            }
            val system = GameSystem.fromExtension(ext) ?: return null
            return build(uri, name, null, system, stream).copy(extras = extras)
        }
    }

    /** Track file names listed in a .cue sheet. */
    private fun cueFiles(uri: Uri): List<String> {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.toString(Charsets.ISO_8859_1) ?: return emptyList()
        return Regex("""(?im)^\s*FILE\s+"?([^"\r\n]+?)"?\s+(BINARY|WAVE|MOTOROLA|AIFF|MP3)\s*$""").findAll(text)
            .map { it.groupValues[1].substringAfterLast('/').substringAfterLast('\\') }.toList()
    }

    private fun build(uri: Uri, fileName: String, inner: String?, system: GameSystem, stream: InputStream): Game {
        val (crc, altCrc, head) = crcAndHeader(system, stream)
        if (system == GameSystem.NEO_GEO) {
            val set = NeoGeo.resolveSet(context, fileName)
            return Game(uri.toString(), fileName, inner, system, crc, set?.let { NeoGeo.nameOfSet(context, it) }, setName = set)
        }
        val header = RomHeader.parse(system, head)
        val shownName = inner ?: fileName
        // A Sega CD BIOS (128 KB, "BOOT ROM" in its header) is not a Mega Drive game.
        if (system == GameSystem.GENESIS && lastSize == 128L * 1024 && (
                header?.name?.contains("BOOT", true) == true || header?.name?.contains("CD", true) == true ||
                    Regex("""(?i)(sega.?cd|mega.?cd|scd|bios)""").containsMatchIn(shownName))) {
            return Game(uri.toString(), fileName, inner, system, crc, "[BIOS] Sega CD")
        }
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
    private var lastSize = 0L

    private fun crcAndHeader(system: GameSystem, stream: InputStream): Triple<String, String?, ByteArray> {
        val crc = CRC32(); val buf = ByteArray(64 * 1024)
        val head = java.io.ByteArrayOutputStream(512)
        val c16 = CRC32(); val c512 = CRC32()
        var pos = 0L
        // Discs and arcade sets are huge: their first 4 MB identify them well enough.
        val limit = if (system.isDisc || system == GameSystem.NEO_GEO) 4L * 1024 * 1024 else Long.MAX_VALUE
        while (pos < limit) {
            val n = stream.read(buf); if (n < 0) break
            crc.update(buf, 0, n)
            if (head.size() < 512) head.write(buf, 0, minOf(n, 512 - head.size()))
            if (pos + n > 16) { val off = maxOf(0L, 16 - pos).toInt(); c16.update(buf, off, n - off) }
            if (pos + n > 512) { val off = maxOf(0L, 512 - pos).toInt(); c512.update(buf, off, n - off) }
            pos += n
        }
        val h = head.toByteArray()
        lastSize = pos
        val alt = when {
            system.core == Core.FCEUMM && h.size >= 4 && h[0] == 'N'.code.toByte() && h[1] == 'E'.code.toByte() &&
                h[2] == 'S'.code.toByte() && h[3] == 0x1A.toByte() -> c16.value
            system == GameSystem.SNES && pos % 1024 == 512L -> c512.value
            else -> null
        }
        return Triple("%08X".format(crc.value), alt?.let { "%08X".format(it) }, h)
    }

    /**
     * Copies (or extracts) the game to a cache folder the core can open by path. The last game's files
     * are kept, so reopening the same (possibly huge CD) game is instant.
     */
    suspend fun prepareRom(game: Game): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "roms").apply { mkdirs() }
        // FinalBurn Neo and .cue sheets need the original file names; everything else gets a safe one.
        val mainName = when {
            game.system == GameSystem.NEO_GEO -> {
                val set = game.setName ?: NeoGeo.resolveSet(context, game.fileName)
                    ?: error("اسم ملف Neo Geo غير معروف: ${game.fileName}")
                "$set.${game.romExtension}"
            }
            game.extras.isNotEmpty() -> game.fileName
            else -> "${game.crc}.${game.romExtension}"
        }
        val needed = buildMap {
            put(mainName, game.uri)
            putAll(game.extras)
        }
        val keep = needed.keys + (if (game.system == GameSystem.NEO_GEO) setOf(BiosFile.NEO_GEO.fileName) else emptySet())
        dir.listFiles()?.forEach { if (it.name !in keep || it.name.endsWith(".tmp")) it.deleteRecursively() }

        val out = File(dir, mainName)
        fun copyTo(target: File, uri: String, inner: String?) {
            val expected = if (inner == null) runCatching {
                DocumentFile.fromSingleUri(context, Uri.parse(uri))?.length()?.takeIf { it > 0 }
                    ?: Uri.parse(uri).path?.let { File(it).length() }
            }.getOrNull() else null
            if (target.exists() && expected != null && target.length() == expected) return
            val tmp = File(target.path + ".tmp")
            val input = context.contentResolver.openInputStream(Uri.parse(uri)) ?: error("Cannot open ${target.name}")
            input.use { stream ->
                if (inner != null) {
                    ZipInputStream(stream).use { zip ->
                        while (true) {
                            val e = zip.nextEntry ?: error("ROM not found in archive")
                            if (e.name.substringAfterLast('/') == inner) { tmp.outputStream().use { zip.copyTo(it) }; break }
                        }
                    }
                } else {
                    tmp.outputStream().use { stream.copyTo(it, 256 * 1024) }
                }
            }
            target.delete()
            if (!tmp.renameTo(target)) error("Cannot write ${target.name}")
        }
        copyTo(out, game.uri, game.innerName)
        game.extras.forEach { (name, uri) -> copyTo(File(dir, name), uri, null) }
        if (game.system == GameSystem.NEO_GEO) {
            // FinalBurn Neo looks for neogeo.zip next to the game.
            val bios = BiosStore.file(context, BiosFile.NEO_GEO)
            if (bios.exists()) bios.copyTo(File(dir, bios.name), overwrite = true)
        }
        out
    }
}
