package com.neon16.gx.data

import android.net.Uri

/** Emulator cores bundled in the APK (see scripts/fetch_cores.sh). */
enum class Core(val library: String, val label: String) {
    SNES9X("libsnes9x_libretro_android.so", "Snes9x"),
    FCEUMM("libfceumm_libretro_android.so", "FCEUmm"),
    GENESIS_PLUS_GX("libgenesis_plus_gx_libretro_android.so", "Genesis Plus GX"),
    PICODRIVE("libpicodrive_libretro_android.so", "PicoDrive"),
}

enum class Family(val label: String) { NINTENDO("نينتندو"), SEGA("سيجا") }

/**
 * Consoles. [dbName] matches the libretro-database / libretro-thumbnails folder names, which is how
 * games are identified (No-Intro CRC), how covers are found and where cheats are downloaded from.
 * [lines] / [ratio] describe the console picture, for pixel-perfect scaling.
 */
enum class GameSystem(
    val label: String,
    val shortLabel: String,
    val dbName: String,
    val extensions: Set<String>,
    val core: Core,
    val family: Family,
    val lines: Int,
    val ratio: Float,
) {
    SNES("Super Nintendo", "SNES", "Nintendo - Super Nintendo Entertainment System",
        setOf("sfc", "smc", "fig", "swc", "bs"), Core.SNES9X, Family.NINTENDO, 224, 4f / 3f),
    NES("Nintendo NES", "NES", "Nintendo - Nintendo Entertainment System",
        setOf("nes", "unf", "unif"), Core.FCEUMM, Family.NINTENDO, 240, 4f / 3f),
    FDS("Famicom Disk System", "FDS", "Nintendo - Family Computer Disk System",
        setOf("fds"), Core.FCEUMM, Family.NINTENDO, 240, 4f / 3f),
    GENESIS("Mega Drive / Genesis", "MD", "Sega - Mega Drive - Genesis",
        setOf("md", "gen", "bin", "smd", "68k"), Core.GENESIS_PLUS_GX, Family.SEGA, 224, 4f / 3f),
    SEGA_32X("Sega 32X", "32X", "Sega - 32X",
        setOf("32x"), Core.PICODRIVE, Family.SEGA, 224, 4f / 3f),
    MASTER_SYSTEM("Master System", "SMS", "Sega - Master System - Mark III",
        setOf("sms"), Core.GENESIS_PLUS_GX, Family.SEGA, 192, 4f / 3f),
    GAME_GEAR("Game Gear", "GG", "Sega - Game Gear",
        setOf("gg"), Core.GENESIS_PLUS_GX, Family.SEGA, 144, 10f / 9f),
    SG1000("SG-1000", "SG", "Sega - SG-1000",
        setOf("sg"), Core.GENESIS_PLUS_GX, Family.SEGA, 192, 4f / 3f);

    val isNintendo: Boolean get() = family == Family.NINTENDO

    /** Mega Drive pad (3 / 6 buttons): Mega Drive / Genesis and 32X. */
    val isMegaDrive: Boolean get() = this == GENESIS || this == SEGA_32X

    companion object {
        val allExtensions: Set<String> = entries.flatMap { it.extensions }.toSet()
        val archiveExtensions = setOf("zip")

        fun fromExtension(ext: String): GameSystem? =
            entries.firstOrNull { ext.lowercase() in it.extensions }

        /** Old library files stored names only. */
        fun parse(name: String?): GameSystem? = entries.firstOrNull { it.name == name }
    }
}

object LibretroUrls {
    private const val DB_RAW = "https://raw.githubusercontent.com/libretro/libretro-database/master"
    private const val THUMBS = "https://thumbnails.libretro.com"

    fun datUrl(system: GameSystem) = "$DB_RAW/metadat/no-intro/${Uri.encode(system.dbName)}.dat"

    fun cheatUrl(system: GameSystem, gameName: String) =
        "$DB_RAW/cht/${Uri.encode(system.dbName)}/${Uri.encode(gameName)}.cht"

    enum class Art(val folder: String) { BOX("Named_Boxarts"), SNAP("Named_Snaps"), TITLE("Named_Titles") }

    /**
     * Cover URLs to try in order: the exact edition on the thumbnail server, the same file on
     * GitHub (mirror), then other region editions of the same game.
     */
    fun coverCandidates(system: GameSystem, dbName: String?, fallbackTitle: String, art: Art = Art.BOX): List<String> {
        val base = TitleMatch.base(dbName ?: fallbackTitle)
        val names = buildList {
            dbName?.let { add(it) }
            listOf("(USA)", "(World)", "(USA, Europe)", "(Europe)", "(Japan)", "(Japan, USA)", "(USA, Europe, Korea)")
                .forEach { add("$base $it") }
        }.distinct()
        val urls = mutableListOf<String>()
        names.forEachIndexed { i, n ->
            urls += artUrl(system, n, art)
            if (i == 0) urls += githubArtUrl(system, n, art)
        }
        return urls.distinct()
    }

    /** libretro-thumbnails replaces these characters with '_' in file names. */
    private fun safeName(name: String) = name.replace(Regex("[&*/:`<>?\\\\|\"]"), "_")

    fun githubArtUrl(system: GameSystem, gameName: String, art: Art = Art.BOX): String {
        val repo = system.dbName.replace(' ', '_')
        return "https://raw.githubusercontent.com/libretro-thumbnails/$repo/master/${art.folder}/${Uri.encode(safeName(gameName))}.png"
    }

    fun artUrl(system: GameSystem, gameName: String, art: Art = Art.BOX): String =
        "$THUMBS/${Uri.encode(system.dbName)}/${art.folder}/${Uri.encode(safeName(gameName))}.png"
}
