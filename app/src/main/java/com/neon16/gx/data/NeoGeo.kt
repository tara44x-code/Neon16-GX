package com.neon16.gx.data

import android.content.Context

/**
 * Neo Geo romsets for FinalBurn Neo. Names come from assets/db/NEO_GEO.tsv (built by
 * scripts/fetch_db.sh from libretro-database): "shortname <TAB> full name <TAB> 1 if Neo Geo".
 */
object NeoGeo {
    private class Table(val names: Map<String, String>, val neoGeo: Set<String>)
    @Volatile private var table: Table? = null

    private fun table(context: Context): Table = table ?: synchronized(this) {
        table ?: runCatching {
            val names = HashMap<String, String>()
            val neo = HashSet<String>()
            context.assets.open("db/NEO_GEO.tsv").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val f = line.split('\t')
                    if (f.size >= 2) {
                        names[f[0]] = f[1]
                        if (f.getOrNull(2) == "1") neo += f[0]
                    }
                }
            }
            Table(names, neo)
        }.getOrDefault(Table(emptyMap(), emptySet())).also { table = it }
    }

    private fun shortName(fileName: String) = fileName.substringBeforeLast('.').lowercase()

    /** mslug.zip / mslug.neo -> "Metal Slug - Super Vehicle-001" */
    fun fullName(context: Context, fileName: String): String? = table(context).names[shortName(fileName)]

    fun isKnownSet(context: Context, fileName: String): Boolean = shortName(fileName) in table(context).neoGeo

    /** Files inside Neo Geo sets look like "201-p1.p1", "201-c1.c1", "n046001a.038" (p/s/m/v/c chips). */
    private val part = Regex("""(?i)(-(p|s|m|v|c)\d{1,2}[a-z]?\.|\.(p|s|m|v|c)\d{1,2}$)""")
    fun looksLikeRomPart(entry: String): Boolean = part.containsMatchIn(entry)
}
