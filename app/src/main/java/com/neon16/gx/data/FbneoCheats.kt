package com.neon16.gx.data

import android.content.Context
import com.swordfish.libretrodroid.Variable
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * FinalBurn Neo ignores the usual libretro cheat codes: it reads its own cheat files
 * (system/fbneo/cheats/<set>.ini, from the official FBNeo-cheats pack bundled by fetch_db.sh) and
 * shows every cheat as a core option "fbneo-cheat-…". This class installs the file for a game and
 * remembers the options the player picked.
 */
object FbneoCheats {
    private const val PREFIX = "fbneo-cheat-"

    private fun cheatsDir(context: Context) = File(BiosStore.systemDir(context), "fbneo/cheats").apply { mkdirs() }
    private fun choices(context: Context, set: String) = File(File(context.filesDir, "cheats").apply { mkdirs() }, "fbneo_$set.json")

    /** Copies <set>.ini out of the bundled pack (once). Returns true if the game has cheats. */
    fun install(context: Context, set: String): Boolean {
        val target = File(cheatsDir(context), "$set.ini")
        if (target.exists() && target.length() > 0) return true
        return runCatching {
            ZipInputStream(context.assets.open("fbneo_cheats.zip").buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: return@runCatching false
                    if (!e.isDirectory && e.name.substringAfterLast('/').equals("$set.ini", ignoreCase = true)) {
                        val tmp = File(target.path + ".tmp")
                        tmp.outputStream().use { zip.copyTo(it) }
                        return@runCatching tmp.renameTo(target)
                    }
                }
                @Suppress("UNREACHABLE_CODE") false
            }
        }.getOrDefault(false)
    }

    fun isCheat(v: Variable) = v.key?.startsWith(PREFIX) == true

    /** Saved choices as core variables, given to the core when the game starts. */
    fun saved(context: Context, set: String): Map<String, String> = runCatching {
        val o = JSONObject(choices(context, set).readText())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    fun save(context: Context, set: String, values: Map<String, String>) {
        val all = saved(context, set) + values
        choices(context, set).writeText(JSONObject(all).toString())
    }

    /** "[Cheat][mslug] Infinite Time; 0 - Disabled|1 - Enabled" -> title + values. */
    fun parse(description: String): Pair<String, List<String>> {
        val title = description.substringBefore(';').replace(Regex("""^\[Cheat]\[[^\]]*]\s*"""), "").trim()
        val values = description.substringAfter(';', "").trim().split('|').map { it.trim() }.filter { it.isNotEmpty() }
        return title to values
    }

    /** "1 - Enabled" -> "Enabled" */
    fun label(value: String) = value.replace(Regex("""^\d+\s*-\s*"""), "")
}
