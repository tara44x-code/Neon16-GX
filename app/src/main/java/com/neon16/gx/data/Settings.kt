package com.neon16.gx.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("neon", Context.MODE_PRIVATE)

    var interfaceName: String
        get() = prefs.getString("name", "NEON16 GX") ?: "NEON16 GX"
        set(v) = prefs.edit { putString("name", v) }

    var theme: Int
        get() = prefs.getInt("theme", 0).coerceIn(0, THEMES.lastIndex)
        set(v) = prefs.edit { putInt("theme", v) }

    /** 0 = smooth, 1 = CRT, 2 = LCD, 3 = sharp */
    var shader: Int
        get() = prefs.getInt("shader", 3)
        set(v) = prefs.edit { putInt("shader", v) }

    var padOpacity: Float
        get() = prefs.getFloat("pad_opacity", 0.75f)
        set(v) = prefs.edit { putFloat("pad_opacity", v) }

    var vibration: Boolean
        get() = prefs.getBoolean("vibration", true)
        set(v) = prefs.edit { putBoolean("vibration", v) }

    var autoSave: Boolean
        get() = prefs.getBoolean("auto_save", true)
        set(v) = prefs.edit { putBoolean("auto_save", v) }

    var audio: Boolean
        get() = prefs.getBoolean("audio", true)
        set(v) = prefs.edit { putBoolean("audio", v) }

    /** Base URL of the user's own Neon16 server, e.g. https://example.com or http://192.168.1.10:8080 */
    var serverUrl: String
        get() = prefs.getString("server_url", "") ?: ""
        set(v) = prefs.edit { putString("server_url", v.trim().trimEnd('/')) }

    var serverToken: String
        get() = prefs.getString("server_token", "") ?: ""
        set(v) = prefs.edit { putString("server_token", v.trim()) }

    var lastLanHost: String
        get() = prefs.getString("lan_host", "") ?: ""
        set(v) = prefs.edit { putString("lan_host", v.trim()) }

    var playerName: String
        get() = prefs.getString("player_name", "Player") ?: "Player"
        set(v) = prefs.edit { putString("player_name", v) }

    companion object {
        val THEMES = listOf(
            "RGB" to 0xFFE040FB,
            "Cyber Blue" to 0xFF00E5FF,
            "Green" to 0xFF39FF14,
            "Red" to 0xFFFF1744,
            "Gold" to 0xFFFFD700,
            "Ice" to 0xFFEEEEFF,
        )
        val SHADERS = listOf("ناعم", "CRT", "LCD", "حاد (بكسل)")
    }
}

data class Cheat(val name: String, val code: String, val enabled: Boolean)

object Cheats {
    fun load(context: Context, gameId: String): List<Cheat> = runCatching {
        val f = Storage.cheatsFile(context, gameId)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Cheat(o.optString("name"), o.optString("code"), o.optBoolean("enabled", true))
        }
    }.getOrDefault(emptyList())

    fun save(context: Context, gameId: String, cheats: List<Cheat>) {
        val arr = JSONArray()
        cheats.forEach { arr.put(JSONObject().put("name", it.name).put("code", it.code).put("enabled", it.enabled)) }
        Storage.cheatsFile(context, gameId).writeText(arr.toString())
    }
}
