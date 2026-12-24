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

    private fun ints(a: JSONArray?) = if (a == null) emptySet() else (0 until a.length()).map { a.getInt(it) }.toSet()
    private fun arr(s: Set<Int>) = JSONArray().apply { s.forEach { put(it) } }

    private fun toJson(m: Macro) = JSONObject().put("id", m.id).put("name", m.name).put("speed", m.speed.toDouble())
        .put("bind", m.bindKey).put("steps", JSONArray().apply {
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
    fun parse(system: GameSystem, cmd: String): List<MacroStep> {
        val held = linkedSetOf<Int>()
        val steps = mutableListOf<MacroStep>()
        for (raw in cmd.trim().split(Regex("\\s+"))) {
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
            steps += MacroStep(dirs, taps - held, held.toSet(), ms)
        }
        return steps
    }
}

/** Ready-made Ultimate Mortal Kombat 3 moves (SNES/Genesis versions). */
object Umk3Presets {
    class Move(val name: String, val cmd: String, val note: String = "")
    class Fighter(val name: String, val moves: List<Move>)

    private fun m(name: String, cmd: String, note: String = "") = Move(name, cmd, note)

    val fighters: List<Fighter> = listOf(
        Fighter("Scorpion", listOf(
            m("رمح Spear", "B B LP"),
            m("انتقال Teleport Punch", "D B HP", "وبالهواء"),
            m("فتلاتي 1 Toasty", "[BL D D U ]BL HK", "نصف الشاشة"),
            m("فتلاتي 2", "[BL F F D U ]BL RN", "قريب"),
        )),
        Fighter("Sub-Zero", listOf(
            m("تجميد Freeze", "D F LP"),
            m("زحلقة Slide", "B+LP+LK+BL"),
            m("نسخة ثلج Ice Clone", "D B LP"),
            m("مطر ثلج Ice Shower", "D F HP"),
            m("فتلاتي 1", "BL BL RN BL RN", "قريب"),
            m("فتلاتي 2 Frosty", "B B D B RN", "خارج مدى الكنسة"),
        )),
        Fighter("Classic Sub-Zero", listOf(
            m("تجميد Freeze", "D F LP"),
            m("زحلقة Slide", "B+LP+LK+BL"),
            m("تجميد أرضي", "D B LK"),
            m("فتلاتي Spine Rip", "D D D F HP", "قريب"),
        )),
        Fighter("Kano", listOf(
            m("سكين Knife Throw", "D B HP"),
            m("كرة مدفع Cannonball", "LK~3000"),
            m("ضربة سكين", "D F HP"),
            m("خنق Chokehold", "D F LP"),
            m("كرة مدفع للأعلى", "F D F HK"),
            m("فتلاتي 1 Skeleton Rip", "[LP F D D F ]LP", "قريب"),
            m("فتلاتي 2 Eye Laser", "LP BL BL HK", "خارج مدى الكنسة"),
        )),
        Fighter("Liu Kang", listOf(
            m("نار عالية", "F F HP"),
            m("نار واطئة", "F F LP"),
            m("ركلة طائرة", "F F HK"),
            m("ركلة دراجة", "LK~4000"),
            m("فتلاتي 1", "F F D D LK", "أي مكان"),
            m("فتلاتي 2", "[BL U D U U ]BL BL+RN", "أي مكان"),
        )),
        Fighter("Kung Lao", listOf(
            m("رمي القبعة", "B F LP"),
            m("انتقال Teleport", "D U"),
            m("دوامة Spin", "F D F RN"),
            m("فتلاتي 1 Hat Slice", "F F B D HP", "قريب/كنسة"),
            m("فتلاتي 2", "RN BL RN BL D", "أي مكان"),
        )),
        Fighter("Reptile", listOf(
            m("بصقة حمض", "F F HP"),
            m("كرة بطيئة", "B B LP+HP"),
            m("كرة سريعة", "F F LP+HP"),
            m("زحلقة", "B+LP+LK+BL"),
            m("اختفاء", "[BL U D HK"),
            m("كوع عكسي", "B F LK"),
            m("فتلاتي 1", "B F D BL", "نصف الشاشة"),
            m("فتلاتي 2", "[BL F F U U ]BL HK", "مدى الكنسة"),
        )),
        Fighter("Ermac", listOf(
            m("نار Fireball", "D B LP"),
            m("انتقال Teleport Punch", "D B HP"),
            m("رفع ورمي Slam", "B D B HK"),
            m("فتلاتي 1", "RN BL RN RN HK", "قريب"),
            m("فتلاتي 2", "[BL D U D D D ]BL BL", "مدى الكنسة"),
        )),
        Fighter("Jax", listOf(
            m("صاروخ", "B F HP"),
            m("صاروخين", "F F B B HP"),
            m("مسكة Gotcha", "F F LP"),
            m("ضربة أرض", "LK~3000"),
            m("لكمة اندفاع", "F F HK"),
            m("فتلاتي 1", "[BL U D F U", "قريب"),
            m("فتلاتي 2", "RN BL RN RN LK", "نصف/كل الشاشة"),
        )),
        Fighter("Sonya", listOf(
            m("حلقات طاقة", "D F LP"),
            m("مسكة رجل", "D+LP+BL"),
            m("لكمة موجة", "F B HP"),
            m("ركلة دراجة صاعدة", "B B D HK"),
            m("فتلاتي 1", "B F D D RN", "أي مكان"),
            m("فتلاتي 2", "[BL [RN U U B D", "نصف/كل الشاشة"),
        )),
        Fighter("Kitana", listOf(
            m("رمي المراوح", "F F LP+HP"),
            m("رفع بالمروحة", "B B B HP"),
            m("لكمة موجة", "D B HP"),
            m("فتلاتي 1", "RN RN BL BL LK", "قريب"),
            m("فتلاتي 2", "B D F F HK", "قريب"),
        )),
        Fighter("Mileena", listOf(
            m("رمي ساي", "HP~2000"),
            m("ركلة انتقال", "F F LK"),
            m("تدحرج", "B B D HK"),
            m("فتلاتي 1", "B B B F LK", "كل الشاشة"),
            m("فتلاتي 2", "D F D F LP", "قريب"),
        )),
        Fighter("Jade", listOf(
            m("بوميرانغ", "B F LP"),
            m("بوميرانغ للأعلى", "B F HP"),
            m("بوميرانغ للأسفل", "B F LK"),
            m("ركلة ظل", "D F LK"),
            m("درع", "B F HK"),
            m("فتلاتي 1", "[BL U U D F ]BL HP", "قريب"),
            m("فتلاتي 2", "RN RN RN BL RN", "قريب"),
        )),
        Fighter("Cyrax", listOf(
            m("شبكة خضراء", "B B LK"),
            m("قنبلة قريبة", "[LK B B HK"),
            m("قنبلة بعيدة", "[LK F F HK"),
            m("انتقال", "F D BL"),
            m("فتلاتي 1", "[BL D D U D HP", "أي مكان"),
            m("فتلاتي 2", "[BL D D F U RN", "قريب"),
        )),
        Fighter("Sektor", listOf(
            m("صاروخ", "F F LP"),
            m("صاروخ موجّه", "F D B HP"),
            m("انتقال وضربة", "F F LK"),
            m("فتلاتي 1", "LP RN RN BL", "مدى الكنسة"),
            m("فتلاتي 2", "F F F B BL", "نصف الشاشة"),
        )),
        Fighter("Smoke (Cyborg)", listOf(
            m("رمح", "B B LP"),
            m("انتقال وضربة", "F F LK"),
            m("اختفاء", "[BL U U RN"),
            m("فتلاتي 1", "[BL U U F D", "نصف/كل الشاشة"),
            m("فتلاتي 2", "[BL [RN D D F U", "مدى الكنسة"),
        )),
        Fighter("Kabal", listOf(
            m("بلازما", "B B HP"),
            m("اندفاع", "B F LK"),
            m("منشار أرضي", "B B B RN"),
            m("فتلاتي 1", "D D B F BL", "كنسة/نصف الشاشة"),
            m("فتلاتي 2", "RN BL BL BL HK", "قريب"),
        )),
        Fighter("Nightwolf", listOf(
            m("سهم", "D B LP"),
            m("فأس", "D F HP"),
            m("اندفاع كتف", "F F LK"),
            m("عاكس", "B B B HK"),
            m("فتلاتي 1", "[BL U U B F BL", "قريب"),
            m("فتلاتي 2", "B B D HP", "نصف الشاشة"),
        )),
        Fighter("Sindel", listOf(
            m("نار", "F F LP"),
            m("صرخة", "F F F HP"),
            m("طيران", "B B F HK"),
            m("نار بالهواء", "D F LK"),
            m("فتلاتي 1", "RN RN BL RN BL", "مدى الكنسة"),
            m("فتلاتي 2", "RN BL BL BL+RN", "قريب"),
        )),
        Fighter("Stryker", listOf(
            m("قنبلة واطئة", "D B LP"),
            m("قنبلة عالية", "D B HP"),
            m("عصا Trip", "F B LP"),
            m("رمي العصا", "F F HK"),
            m("رشاش", "B F HP"),
            m("فتلاتي 1", "D F D F BL", "قريب"),
            m("فتلاتي 2", "F F F LK", "كل الشاشة"),
        )),
        Fighter("Shang Tsung", listOf(
            m("جمجمة", "B B HP"),
            m("جمجمتين", "B B F HP"),
            m("ثلاث جماجم", "B B F F HP"),
            m("جماجم بركانية", "F B B LK"),
            m("فتلاتي 1", "[LP D F F D ]LP", "قريب"),
            m("فتلاتي 2", "[LP RN BL RN BL ]LP", "قريب"),
        )),
        Fighter("Noob Saibot", listOf(
            m("نار معطّلة", "D F LP"),
            m("انتقال", "D U"),
            m("رمي الظل", "F F HP"),
        )),
        Fighter("Rain", listOf(
            m("كرة تحكم", "D F HP"),
            m("رفع البرق", "B B HP"),
            m("ركلة دائرية", "B+HK"),
        )),
        Fighter("Smoke (Human)", listOf(
            m("رمح", "B B LP"),
            m("انتقال وضربة", "D B HP"),
            m("فتلاتي 1", "RN BL RN RN HK", "قريب"),
        )),
    )
}
