package com.neon16.gx.data

import android.content.Context
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Direction relative to the fighter: FORWARD/BACK flip when the player faces left. */
enum class MDir(val code: Char) { UP('U'), DOWN('D'), FORWARD('F'), BACK('B') }

/**
 * One step of a move. [taps] are pressed for [holdMs] then let go; [held] stay down across the
 * following steps that also hold them ("Hold BL, D, D, U, release BL"). After the step comes a
 * pause of [gapMs] with the stick in the middle.
 */
data class MacroStep(
    val dirs: Set<MDir> = emptySet(),
    val taps: Set<Int> = emptySet(),
    val held: Set<Int> = emptySet(),
    val holdMs: Int = DEFAULT_HOLD,
    val gapMs: Int = DEFAULT_GAP,
) {
    val isEmpty get() = dirs.isEmpty() && taps.isEmpty() && held.isEmpty()

    companion object {
        const val DEFAULT_HOLD = 50
        const val DEFAULT_GAP = 34
    }
}

/** A named button that plays a list of steps (special move, fatality…). [bindKey] = gamepad button or -1. */
data class Macro(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val steps: List<MacroStep>,
    val speed: Float = 1f,
    val bindKey: Int = -1,
    /** The fighter this button belongs to ("" = general): only the chosen fighter's buttons show. */
    val fighter: String = "",
)

object MacroStore {
    private fun file(context: Context, gameKey: String) =
        File(File(context.filesDir, "macros").apply { mkdirs() }, "$gameKey.json")

    fun load(context: Context, gameKey: String): List<Macro> = runCatching {
        val arr = JSONArray(file(context, gameKey).readText())
        (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun save(context: Context, gameKey: String, macros: List<Macro>) {
        val arr = JSONArray()
        macros.forEach { arr.put(toJson(it)) }
        file(context, gameKey).writeText(arr.toString())
    }

    private fun activeFile(context: Context, gameKey: String) =
        File(File(context.filesDir, "macros").apply { mkdirs() }, "$gameKey.fighter")

    /** The fighter whose buttons are on screen for this game. */
    fun loadActive(context: Context, gameKey: String): String =
        runCatching { activeFile(context, gameKey).readText() }.getOrDefault("")

    fun saveActive(context: Context, gameKey: String, fighter: String) {
        runCatching { activeFile(context, gameKey).writeText(fighter) }
    }

    private fun ints(a: JSONArray?) = if (a == null) emptySet() else (0 until a.length()).map { a.getInt(it) }.toSet()
    private fun arr(s: Set<Int>) = JSONArray().apply { s.forEach { put(it) } }

    private fun toJson(m: Macro) = JSONObject().put("id", m.id).put("name", m.name).put("speed", m.speed.toDouble())
        .put("bind", m.bindKey).put("f", m.fighter).put("steps", JSONArray().apply {
            m.steps.forEach { s ->
                put(JSONObject().put("d", s.dirs.joinToString("") { it.code.toString() }).put("t", arr(s.taps))
                    .put("h", arr(s.held)).put("ms", s.holdMs).put("gap", s.gapMs))
            }
        })

    private fun fromJson(o: JSONObject): Macro {
        val steps = o.optJSONArray("steps") ?: JSONArray()
        return Macro(
            id = o.optString("id").ifEmpty { UUID.randomUUID().toString().take(8) },
            name = o.optString("name"),
            speed = o.optDouble("speed", 1.0).toFloat(),
            bindKey = o.optInt("bind", -1),
            fighter = o.optString("f", ""),
            steps = (0 until steps.length()).map { i ->
                val s = steps.getJSONObject(i)
                MacroStep(
                    dirs = s.optString("d").mapNotNull { c -> MDir.entries.firstOrNull { it.code == c } }.toSet(),
                    taps = ints(s.optJSONArray("t")),
                    held = ints(s.optJSONArray("h")),
                    holdMs = s.optInt("ms", MacroStep.DEFAULT_HOLD),
                    gapMs = s.optInt("gap", MacroStep.DEFAULT_GAP),
                )
            },
        )
    }
}

/**
 * Mortal Kombat buttons. Ultimate MK3 default layouts:
 *  Mega Drive 6-button: A = LP, X = HP, C = LK, Z = HK, B = Block, Y = Run.
 *  SNES: Y = HP, B = LP, X = HK, A = LK, L = Block, R = Run.
 */
enum class MkAction(val label: String) { HP("HP"), LP("LP"), HK("HK"), LK("LK"), BL("BL"), RN("RN") }

object MkLayout {
    fun keyCode(system: GameSystem, a: MkAction): Int = if (system.isMegaDrive) when (a) {
        // Genesis Plus GX: Sega A = RetroPad Y, B = B, C = A, X = L, Y = X, Z = R
        MkAction.LP -> KeyEvent.KEYCODE_BUTTON_Y
        MkAction.HP -> KeyEvent.KEYCODE_BUTTON_L1
        MkAction.LK -> KeyEvent.KEYCODE_BUTTON_A
        MkAction.HK -> KeyEvent.KEYCODE_BUTTON_R1
        MkAction.BL -> KeyEvent.KEYCODE_BUTTON_B
        MkAction.RN -> KeyEvent.KEYCODE_BUTTON_X
    } else when (a) {
        MkAction.HP -> KeyEvent.KEYCODE_BUTTON_Y
        MkAction.LP -> KeyEvent.KEYCODE_BUTTON_B
        MkAction.HK -> KeyEvent.KEYCODE_BUTTON_X
        MkAction.LK -> KeyEvent.KEYCODE_BUTTON_A
        MkAction.BL -> KeyEvent.KEYCODE_BUTTON_L1
        MkAction.RN -> KeyEvent.KEYCODE_BUTTON_R1
    }

    fun describe(system: GameSystem): String = if (system.isMegaDrive)
        "ميغا درايف (يد 6 أزرار): A=LP • X=HP • C=LK • Z=HK • B=بلوك • Y=ركض"
    else "SNES: B=LP • Y=HP • A=LK • X=HK • L=بلوك • R=ركض"

    /**
     * Turns a move written like the usual move lists into steps:
     *   "B B LP"            back, back, low punch
     *   "B+LP+LK+BL"        all at the same time
     *   "[BL D D U ]BL HK"  hold Block during D, D, U, let go, then HK
     *   "LK~3000"           hold LK for 3 seconds
     */
    fun parse(system: GameSystem, cmd: String, gapMs: Int = MacroStep.DEFAULT_GAP): List<MacroStep> {
        val held = linkedSetOf<Int>()
        val steps = mutableListOf<MacroStep>()
        for (raw in cmd.trim().split(Regex("[\\s,]+"))) {
            if (raw.isEmpty()) continue
            if (raw.startsWith("[") || raw.startsWith("]")) {
                val a = MkAction.valueOf(raw.substring(1))
                if (raw[0] == '[') held += keyCode(system, a) else held -= keyCode(system, a)
                continue
            }
            val (body, ms) = raw.split('~').let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: MacroStep.DEFAULT_HOLD) }
            val dirs = mutableSetOf<MDir>()
            val taps = mutableSetOf<Int>()
            for (part in body.split('+')) {
                val action = MkAction.entries.firstOrNull { it.name == part }
                if (action != null) taps += keyCode(system, action)
                else part.forEach { c -> MDir.entries.firstOrNull { it.code == c }?.let { dirs += it } }
            }
            steps += MacroStep(dirs, taps - held, held.toSet(), ms, gapMs)
        }
        return steps
    }
}
