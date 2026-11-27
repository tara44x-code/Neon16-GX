package com.neon16.gx.core

import android.view.KeyEvent

/** One physical button on the on-screen pad: what it shows and which RetroPad key it sends. */
data class PadButton(val label: String, val keyCode: Int)

/**
 * Supported consoles. Each one is backed by a libretro core that the CI workflow downloads into
 * app/src/main/jniLibs/<abi>/ before building (see .github/workflows/android.yml).
 */
enum class ConsoleSystem(
    val id: String,
    val label: String,
    val arabicName: String,
    val coreLibrary: String,
    val coreName: String,
    val extensions: Set<String>,
    val color: Long,
    /** Face buttons, laid out right-to-left / bottom-to-top on the pad. */
    val faceButtons: List<PadButton>,
    val hasShoulders: Boolean,
) {
    SNES(
        id = "snes",
        label = "SNES",
        arabicName = "سوبر نينتندو",
        coreLibrary = "libsnes9x_libretro_android.so",
        coreName = "Snes9x",
        extensions = setOf("sfc", "smc", "fig", "swc", "bs"),
        color = 0xFFE040FB,
        faceButtons = listOf(
            PadButton("A", KeyEvent.KEYCODE_BUTTON_A),
            PadButton("B", KeyEvent.KEYCODE_BUTTON_B),
            PadButton("X", KeyEvent.KEYCODE_BUTTON_X),
            PadButton("Y", KeyEvent.KEYCODE_BUTTON_Y),
        ),
        hasShoulders = true,
    ),
    NES(
        id = "nes",
        label = "NES",
        arabicName = "نينتندو NES",
        coreLibrary = "libfceumm_libretro_android.so",
        coreName = "FCEUmm",
        extensions = setOf("nes", "fds", "unf", "unif"),
        color = 0xFFFF1744,
        faceButtons = listOf(
            PadButton("A", KeyEvent.KEYCODE_BUTTON_A),
            PadButton("B", KeyEvent.KEYCODE_BUTTON_B),
        ),
        hasShoulders = false,
    ),
    SEGA(
        id = "sega",
        label = "SEGA",
        arabicName = "سيجا",
        coreLibrary = "libgenesis_plus_gx_libretro_android.so",
        coreName = "Genesis Plus GX",
        // Mega Drive / Genesis, Master System, Game Gear, SG-1000
        extensions = setOf("md", "gen", "smd", "bin", "sms", "gg", "sg"),
        color = 0xFF00E5FF,
        // Genesis Plus GX RetroPad mapping: Y = A, B = B, A = C
        faceButtons = listOf(
            PadButton("C", KeyEvent.KEYCODE_BUTTON_A),
            PadButton("B", KeyEvent.KEYCODE_BUTTON_B),
            PadButton("A", KeyEvent.KEYCODE_BUTTON_Y),
        ),
        hasShoulders = false,
    );

    /** Master System / Game Gear use buttons "1" and "2" instead of A/B/C. */
    fun faceButtonsFor(extension: String): List<PadButton> =
        if (this == SEGA && extension.lowercase() in setOf("sms", "gg", "sg")) {
            listOf(PadButton("2", KeyEvent.KEYCODE_BUTTON_A), PadButton("1", KeyEvent.KEYCODE_BUTTON_B))
        } else faceButtons

    companion object {
        fun fromExtension(ext: String): ConsoleSystem? {
            val e = ext.lowercase().removePrefix(".")
            return entries.firstOrNull { e in it.extensions }
        }

        fun fromId(id: String?): ConsoleSystem? = entries.firstOrNull { it.id.equals(id, true) || it.name.equals(id, true) }

        val allExtensions: Set<String> get() = entries.flatMap { it.extensions }.toSet()
    }
}
