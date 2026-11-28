package com.neon16.gx.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.zip.ZipInputStream

/**
 * BIOS files added by the player. Sega CD BIOS images are recognised by their size (128 KB) and the
 * region letter in their cartridge-style header, whatever the file is called; neogeo.zip by name.
 */
object BiosStore {
    fun systemDir(context: Context) = File(context.filesDir, "system").apply { mkdirs() }
    private fun fbneoDir(context: Context) = File(systemDir(context), "fbneo").apply { mkdirs() }

    fun file(context: Context, bios: BiosFile) = File(systemDir(context), bios.fileName)

    fun isPresent(context: Context, bios: BiosFile) = file(context, bios).let { it.exists() && it.length() > 0 }

    /** Null when the system can start; otherwise a message naming what is missing. */
    fun missingMessage(context: Context, system: GameSystem): String? = when (system) {
        GameSystem.SEGA_CD ->
            if (BiosFile.forSystem(system).any { isPresent(context, it) }) null
            else "ألعاب Sega CD تحتاج ملف BIOS (مثل bios_CD_U.bin). أضفه من الإعدادات ← ملفات BIOS."
        GameSystem.NEO_GEO ->
            if (isPresent(context, BiosFile.NEO_GEO)) null
            else "ألعاب Neo Geo تحتاج ملف neogeo.zip. أضفه من الإعدادات ← ملفات BIOS (أو حطه بمجلد الألعاب)."
        else -> null
    }

    /** True if a file with this name looks like a BIOS (so a folder scan imports it instead of listing it as a game). */
    fun looksLikeBios(name: String): Boolean {
        val n = name.lowercase()
        return n == "neogeo.zip" || (n.endsWith(".bin") && (n.startsWith("bios_cd") ||
            ((n.contains("scd") || n.contains("mega-cd") || n.contains("mega cd") || n.contains("sega cd") || n.contains("segacd")) && n.contains("bios"))))
    }

    /** Copies a BIOS picked by the player. Returns the BIOS it was stored as, or null if not recognised. */
    fun import(context: Context, uri: Uri, displayName: String): List<BiosFile> {
        val size = androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)?.length() ?: 0L
        if (size > 8L * 1024 * 1024) return emptyList()   // a BIOS is never this big (protects memory)
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return emptyList()
        return importBytes(context, bytes, displayName)
    }

    fun importBytes(context: Context, bytes: ByteArray, displayName: String): List<BiosFile> {
        val name = displayName.lowercase()
        if (name.endsWith(".zip")) {
            if (name != "neogeo.zip" && !zipLooksLikeNeoGeoBios(bytes)) return emptyList()
            write(file(context, BiosFile.NEO_GEO), bytes)
            write(File(fbneoDir(context), BiosFile.NEO_GEO.fileName), bytes)
            return listOf(BiosFile.NEO_GEO)
        }
        if (bytes.size != 128 * 1024 && bytes.size != 256 * 1024) return emptyList()
        val region = regionOf(bytes, name)
        val targets = when (region) {
            'U' -> listOf(BiosFile.SEGA_CD_US)
            'E' -> listOf(BiosFile.SEGA_CD_EU)
            'J' -> listOf(BiosFile.SEGA_CD_JP)
            // Unknown region: use it for every region that has no BIOS yet.
            else -> BiosFile.forSystem(GameSystem.SEGA_CD).filter { !isPresent(context, it) }
                .ifEmpty { listOf(BiosFile.SEGA_CD_US) }
        }
        targets.forEach { write(file(context, it), bytes) }
        return targets
    }

    fun remove(context: Context, bios: BiosFile) {
        file(context, bios).delete()
        if (bios == BiosFile.NEO_GEO) File(fbneoDir(context), bios.fileName).delete()
    }

    private fun write(target: File, bytes: ByteArray) {
        val tmp = File(target.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }

    /** Region from the file name first, then from the Mega Drive style header ($1F0). */
    private fun regionOf(bytes: ByteArray, name: String): Char? {
        val byName = when {
            Regex("""(^|[^a-z])(us|usa|u)([^a-z]|$)""").containsMatchIn(name) || name.contains("sega cd") || name.contains("segacd") -> 'U'
            Regex("""(^|[^a-z])(eu|europe|e)([^a-z]|$)""").containsMatchIn(name) -> 'E'
            Regex("""(^|[^a-z])(jp|japan|j)([^a-z]|$)""").containsMatchIn(name) -> 'J'
            else -> null
        }
        if (byName != null) return byName
        if (bytes.size < 0x200) return null
        val field = String(bytes, 0x1F0, 3, Charsets.ISO_8859_1).trim().uppercase()
        return field.singleOrNull()?.takeIf { it in "UEJ" }
    }

    private fun zipLooksLikeNeoGeoBios(bytes: ByteArray): Boolean = runCatching {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var n = 0
            while (n < 40) {
                val e = zip.nextEntry ?: break
                val en = e.name.lowercase()
                if (en.startsWith("sp-") || en.contains("sfix") || en.contains("000-lo") || en.contains("sm1")) return@runCatching true
                n++
            }
            false
        }
    }.getOrDefault(false)
}
