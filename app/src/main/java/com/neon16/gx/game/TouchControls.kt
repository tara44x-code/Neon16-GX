package com.neon16.gx.game

import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neon16.gx.data.Core
import com.neon16.gx.data.GameSystem
import com.neon16.gx.ui.Neon
import kotlinx.coroutines.delay
import kotlin.math.hypot

/**
 * Button chain (checked in both sources):
 *  LibretroDroid: Android BUTTON_A -> RetroPad A, B -> B, X -> X, Y -> Y, L1 -> L, R1 -> R.
 *  Snes9x / FCEUmm: RetroPad = the console's own buttons (A, B, X, Y, L, R).
 *  Genesis Plus GX / PicoDrive: RetroPad Y -> Sega A, B -> B, A -> C, L -> X, X -> Y, R -> Z, Select -> Mode;
 *                   Master System / Game Gear: B -> button 1, A -> button 2.
 */
object SegaKeys {
    const val A = KeyEvent.KEYCODE_BUTTON_Y
    const val B = KeyEvent.KEYCODE_BUTTON_B
    const val C = KeyEvent.KEYCODE_BUTTON_A
    const val X = KeyEvent.KEYCODE_BUTTON_L1
    const val Y = KeyEvent.KEYCODE_BUTTON_X
    const val Z = KeyEvent.KEYCODE_BUTTON_R1
    const val START = KeyEvent.KEYCODE_BUTTON_START
    const val MODE = KeyEvent.KEYCODE_BUTTON_SELECT
    const val ONE = KeyEvent.KEYCODE_BUTTON_B
    const val TWO = KeyEvent.KEYCODE_BUTTON_A
}

data class ControlsConfig(
    val system: GameSystem,
    val sixButtons: Boolean,
    val opacity: Float,
    val scale: Float,
    val haptics: Boolean,
    val rewindEnabled: Boolean,
    val turbo: Boolean = true,
)

/** Fixed (non-button) pieces of the overlay that can also be moved. */
object CtrlIds {
    const val TOP = "TOP"
    const val DPAD = "DPAD"
}

/** Offset (dp) and size of one control relative to its default spot; [hidden] removes it while playing. */
data class GroupPos(val dx: Float = 0f, val dy: Float = 0f, val scale: Float = 1f, val hidden: Boolean = false)

/** Per-console layout: every single button can be moved, resized or hidden. */
data class ControlsLayout(val groups: Map<String, GroupPos> = emptyMap()) {
    operator fun get(id: String) = groups[id] ?: GroupPos()
    fun with(id: String, p: GroupPos) = copy(groups = groups + (id to p))

    fun encode(): String = groups.entries.joinToString(";") { (g, p) -> "$g,${p.dx},${p.dy},${p.scale},${p.hidden}" }

    companion object {
        fun decode(s: String?): ControlsLayout = ControlsLayout(
            s.orEmpty().split(';').mapNotNull { e ->
                val f = e.split(',')
                if (f.size < 4 || f[0].isBlank()) return@mapNotNull null
                f[0] to GroupPos(
                    f[1].toFloatOrNull() ?: 0f, f[2].toFloatOrNull() ?: 0f, f[3].toFloatOrNull() ?: 1f,
                    f.getOrNull(4)?.toBooleanStrictOrNull() ?: false,
                )
            }.toMap()
        )
    }
}

enum class PadKind { FACE, PILL, SHOULDER }

/**
 * One on-screen button. Position = [align] corner of the screen, moved by ([bx], [by]) dp
 * towards the middle (x from the side, y up from the bottom / down from the top).
 */
data class PadItem(
    val id: String,
    val label: String,
    val keyCode: Int,
    val align: Alignment,
    val bx: Float,
    val by: Float,
    val kind: PadKind = PadKind.FACE,
    val sizeFactor: Float = 1f,
    val colorT: Float = 0f,
    val turbo: Boolean = false,
)

/** Every button for this console with its default place. Also used by the layout editor for names. */
fun padItems(cfg: ControlsConfig): List<PadItem> {
    val b = 58f * cfg.scale
    val br = Alignment.BottomEnd
    val bc = Alignment.BottomCenter
    val sys = cfg.system
    val list = mutableListOf<PadItem>()
    when {
        sys == GameSystem.SNES -> {
            list += PadItem("BTN_A", "A", KeyEvent.KEYCODE_BUTTON_A, br, 0f, b * 1.05f, colorT = 0f)
            list += PadItem("BTN_B", "B", KeyEvent.KEYCODE_BUTTON_B, br, b * 1.05f, 0f, colorT = 0.33f)
            list += PadItem("BTN_X", "X", KeyEvent.KEYCODE_BUTTON_X, br, b * 1.05f, b * 2.1f, colorT = 0.66f)
            list += PadItem("BTN_Y", "Y", KeyEvent.KEYCODE_BUTTON_Y, br, b * 2.1f, b * 1.05f, colorT = 1f)
            list += PadItem("BTN_L", "L", KeyEvent.KEYCODE_BUTTON_L1, Alignment.TopStart, 0f, 0f, PadKind.SHOULDER)
            list += PadItem("BTN_R", "R", KeyEvent.KEYCODE_BUTTON_R1, Alignment.TopEnd, 0f, 0f, PadKind.SHOULDER)
            list += PadItem("BTN_SELECT", "SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, bc, -50f, 0f, PadKind.PILL)
            list += PadItem("BTN_START", "START", KeyEvent.KEYCODE_BUTTON_START, bc, 50f, 0f, PadKind.PILL)
        }
        sys.core == Core.FCEUMM -> {
            list += PadItem("BTN_A", "A", KeyEvent.KEYCODE_BUTTON_A, br, 0f, b * 0.45f, sizeFactor = 1.15f, colorT = 0f)
            list += PadItem("BTN_B", "B", KeyEvent.KEYCODE_BUTTON_B, br, b * 1.4f, 0f, sizeFactor = 1.15f, colorT = 1f)
            if (cfg.turbo) {
                list += PadItem("TURBO_A", "A⚡", KeyEvent.KEYCODE_BUTTON_A, br, 0f, b * 1.95f, sizeFactor = 0.8f, colorT = 0.3f, turbo = true)
                list += PadItem("TURBO_B", "B⚡", KeyEvent.KEYCODE_BUTTON_B, br, b * 1.4f, b * 1.45f, sizeFactor = 0.8f, colorT = 0.7f, turbo = true)
            }
            list += PadItem("BTN_SELECT", "SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, bc, -50f, 0f, PadKind.PILL)
            list += PadItem("BTN_START", "START", KeyEvent.KEYCODE_BUTTON_START, bc, 50f, 0f, PadKind.PILL)
        }
        sys.isMegaDrive && cfg.sixButtons -> {
            list += PadItem("BTN_C", "C", SegaKeys.C, br, 0f, 0f, colorT = 0.4f)
            list += PadItem("BTN_B", "B", SegaKeys.B, br, b * 1.17f, 0f, colorT = 0.2f)
            list += PadItem("BTN_A", "A", SegaKeys.A, br, b * 2.34f, 0f, colorT = 0f)
            list += PadItem("BTN_Z", "Z", SegaKeys.Z, br, b * 0.08f, b * 1.2f, sizeFactor = 0.85f, colorT = 1f)
            list += PadItem("BTN_Y", "Y", SegaKeys.Y, br, b * 1.1f, b * 1.2f, sizeFactor = 0.85f, colorT = 0.8f)
            list += PadItem("BTN_X", "X", SegaKeys.X, br, b * 2.12f, b * 1.2f, sizeFactor = 0.85f, colorT = 0.6f)
            list += PadItem("BTN_MODE", "MODE", SegaKeys.MODE, bc, -50f, 0f, PadKind.PILL)
            list += PadItem("BTN_START", "START", SegaKeys.START, bc, 50f, 0f, PadKind.PILL)
        }
        sys.isMegaDrive -> {
            list += PadItem("BTN_C", "C", SegaKeys.C, br, 0f, b * 0.5f, colorT = 0.4f)
            list += PadItem("BTN_B", "B", SegaKeys.B, br, b * 1.17f, b * 0.25f, colorT = 0.2f)
            list += PadItem("BTN_A", "A", SegaKeys.A, br, b * 2.34f, 0f, colorT = 0f)
            list += PadItem("BTN_START", "START", SegaKeys.START, bc, 0f, 0f, PadKind.PILL)
        }
        sys == GameSystem.NEO_GEO -> {
            // FinalBurn Neo (classic pad): A -> RetroPad B, B -> A, C -> Y, D -> X, coin = Select.
            list += PadItem("BTN_A", "A", KeyEvent.KEYCODE_BUTTON_B, br, b * 3.45f, 0f, colorT = 0f)
            list += PadItem("BTN_B", "B", KeyEvent.KEYCODE_BUTTON_A, br, b * 2.3f, b * 0.35f, colorT = 0.33f)
            list += PadItem("BTN_C", "C", KeyEvent.KEYCODE_BUTTON_Y, br, b * 1.15f, b * 0.6f, colorT = 0.66f)
            list += PadItem("BTN_D", "D", KeyEvent.KEYCODE_BUTTON_X, br, 0f, b * 0.8f, colorT = 1f)
            list += PadItem("BTN_SELECT", "COIN", KeyEvent.KEYCODE_BUTTON_SELECT, bc, -50f, 0f, PadKind.PILL)
            list += PadItem("BTN_START", "START", KeyEvent.KEYCODE_BUTTON_START, bc, 50f, 0f, PadKind.PILL)
        }
        else -> { // Master System, Game Gear, SG-1000
            list += PadItem("BTN_2", "2", SegaKeys.TWO, br, 0f, b / 3f, sizeFactor = 1.1f, colorT = 1f)
            list += PadItem("BTN_1", "1", SegaKeys.ONE, br, b * 1.3f, 0f, sizeFactor = 1.1f, colorT = 0f)
            list += PadItem("BTN_START", if (sys == GameSystem.MASTER_SYSTEM) "PAUSE" else "START", SegaKeys.START, bc, 0f, 0f, PadKind.PILL)
        }
    }
    return list
}

const val MACRO_PREFIX = "MACRO_"
const val MACRO_FLIP = "MACRO_FLIP"
const val MACRO_FIGHTER = "MACRO_FIGHTER"

/** A move button: one tap plays the whole move. */
@Composable
private fun MacroPill(
    label: String, active: Boolean, haptics: Boolean, onTap: () -> Unit,
    color: Color = Neon.Magenta, text: String = label,
) {
    var pressed by remember { mutableStateOf(false) }
    val view = LocalView.current
    val tap by rememberUpdatedState(onTap)
    val shape = RoundedCornerShape(14.dp)
    val lit = pressed || active
    Box(
        Modifier.height(40.dp).widthIn(min = 84.dp, max = 144.dp)
            .background(if (lit) color.copy(alpha = 0.55f) else Neon.Surface.copy(alpha = 0.7f), shape)
            .border(2.dp, color, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true
                    if (haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    tap()   // fire on touch, not on release: timing matters in a fight
                    waitForUpOrCancellation()
                    pressed = false
                }
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (lit) Neon.Bg else Neon.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Human names for the layout editor. */
fun controlLabel(cfg: ControlsConfig, id: String): String = when (id) {
    CtrlIds.TOP -> "الشريط العلوي"
    CtrlIds.DPAD -> "الأسهم"
    MACRO_FLIP -> "زر الاتجاه ⇄"
    MACRO_FIGHTER -> "زر الشخصية 👤"
    else -> padItems(cfg).firstOrNull { it.id == id }?.label?.let { "زر $it" } ?: id
}

@Composable
fun TouchControls(
    cfg: ControlsConfig,
    fastForward: Boolean,
    onKey: (keyCode: Int, pressed: Boolean) -> Unit,
    onDpad: (x: Float, y: Float) -> Unit,
    onMenu: () -> Unit,
    onToggleFastForward: () -> Unit,
    onRewind: (Boolean) -> Unit,
    layout: ControlsLayout = ControlsLayout(),
    editing: Boolean = false,
    selected: String? = null,
    onSelect: (String) -> Unit = {},
    onMove: (String, dxDp: Float, dyDp: Float) -> Unit = { _, _, _ -> },
    recording: Boolean = false,
    onScreenshot: () -> Unit = {},
    onRecord: () -> Unit = {},
    macros: List<Pair<String, String>> = emptyList(),
    onMacro: (String) -> Unit = {},
    playingMacro: String? = null,
    facingRight: Boolean = true,
    onFlip: () -> Unit = {},
    autoFacing: Boolean = false,
    fighterLabel: String? = null,
    onFighter: () -> Unit = {},
) {
    val s = cfg.scale
    val items = remember(cfg) { padItems(cfg) }
    Box(Modifier.fillMaxSize().alpha(if (editing) 1f else cfg.opacity).safeDrawingPadding().padding(12.dp)) {
        @Composable
        fun movable(id: String, align: Alignment, origin: TransformOrigin, baseX: Float, baseY: Float, content: @Composable () -> Unit) {
            val pos = layout[id]
            if (pos.hidden && !editing) return
            MovableGroup(id, align, origin, baseX, baseY, pos, editing, selected == id, onSelect, onMove) {
                Box(Modifier.alpha(if (pos.hidden) 0.3f else 1f)) { content() }
            }
        }

        // Top bar: rewind / menu / fast-forward / screenshot / record (the menu can never be hidden)
        movable(CtrlIds.TOP, Alignment.TopCenter, TransformOrigin(0.5f, 0f), 0f, 0f) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (cfg.rewindEnabled) IconPad(Icons.Default.FastRewind, active = false, hold = onRewind, haptics = cfg.haptics)
                IconPad(Icons.Default.Menu, active = false, tap = onMenu, haptics = cfg.haptics)
                IconPad(Icons.Default.FastForward, active = fastForward, tap = onToggleFastForward, haptics = cfg.haptics)
                IconPad(Icons.Default.PhotoCamera, active = false, tap = onScreenshot, haptics = cfg.haptics)
                IconPad(Icons.Default.FiberManualRecord, active = recording, tap = onRecord, haptics = cfg.haptics,
                    activeColor = Color(0xFFFF3B3B))
            }
        }
        if (layout[CtrlIds.TOP].hidden && !editing) {
            // Hidden top bar: keep a faint menu button so the player is never stuck.
            Box(Modifier.align(Alignment.TopCenter).alpha(0.35f)) { IconPad(Icons.Default.Menu, false, cfg.haptics, tap = onMenu) }
        }

        movable(CtrlIds.DPAD, Alignment.BottomStart, TransformOrigin(0f, 1f), 8f, 8f) {
            DPad(Modifier, 160.dp * s, cfg.haptics, onDpad)
        }

        items.forEach { item ->
            val origin = when (item.align) {
                Alignment.TopStart -> TransformOrigin(0f, 0f)
                Alignment.TopEnd -> TransformOrigin(1f, 0f)
                Alignment.BottomCenter -> TransformOrigin(0.5f, 1f)
                else -> TransformOrigin(1f, 1f)
            }
            movable(item.id, item.align, origin, item.bx, item.by) {
                when (item.kind) {
                    PadKind.FACE -> FaceButton(item.label, 58.dp * s * item.sizeFactor, Neon.pad.sample(item.colorT),
                        item.keyCode, cfg.haptics, item.turbo, onKey)
                    PadKind.PILL -> PillButton(item.label, item.keyCode, cfg.haptics, onKey, 72.dp, 30.dp)
                    PadKind.SHOULDER -> PillButton(item.label, item.keyCode, cfg.haptics, onKey, 92.dp * s, 40.dp * s)
                }
            }
        }

        // Move buttons (special moves / fatalities made by the player) + the facing switch.
        if (macros.isNotEmpty() || fighterLabel != null) {
            if (fighterLabel != null) movable(MACRO_FIGHTER, Alignment.TopStart, TransformOrigin(0f, 0f), 0f, 104f) {
                MacroPill(fighterLabel, active = false, haptics = cfg.haptics, onTap = onFighter,
                    color = Neon.Magenta, text = "👤 $fighterLabel ▾")
            }
            movable(MACRO_FLIP, Alignment.TopStart, TransformOrigin(0f, 0f), 0f, 58f) {
                MacroPill(if (facingRight) "⇄  ←أنا→" else "⇄  ←أنا", active = false, haptics = cfg.haptics, onTap = onFlip,
                    color = Neon.Cyan, text = (if (autoFacing) "🤖 " else "") + (if (facingRight) "اتجاهي ➡" else "⬅ اتجاهي"))
            }
            macros.forEachIndexed { i, (id, name) ->
                // Five per column, more columns toward the middle; each can be moved like any button.
                movable(MACRO_PREFIX + id, Alignment.TopEnd, TransformOrigin(1f, 0f), (i / 5) * 150f, 58f + (i % 5) * 46f) {
                    MacroPill(name, active = playingMacro == id, haptics = cfg.haptics, onTap = { onMacro(id) })
                }
            }
        }
    }
}

/**
 * A control placed at [align] + base offset, moved by [pos]. In edit mode it intercepts touches
 * (before its buttons see them): tap selects it, drag moves it.
 */
@Composable
private fun BoxScope.MovableGroup(
    id: String,
    align: Alignment,
    origin: TransformOrigin,
    baseX: Float,
    baseY: Float,
    pos: GroupPos,
    editing: Boolean,
    isSelected: Boolean,
    onSelect: (String) -> Unit,
    onMove: (String, Float, Float) -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val currentPos by rememberUpdatedState(pos)
    // Base offsets point towards the middle of the screen from the anchored corner.
    val sx = when (align) { Alignment.BottomEnd, Alignment.TopEnd, Alignment.CenterEnd -> -baseX; else -> baseX }
    val sy = when (align) { Alignment.TopStart, Alignment.TopEnd, Alignment.TopCenter -> baseY; else -> -baseY }
    Box(
        Modifier.align(align)
            .offset((sx + pos.dx).dp, (sy + pos.dy).dp)
            .graphicsLayer { scaleX = pos.scale; scaleY = pos.scale; transformOrigin = origin }
            .then(
                if (!editing) Modifier
                else Modifier
                    .border(
                        if (isSelected) 2.dp else 1.dp,
                        if (isSelected) Neon.Magenta else Neon.Cyan.copy(alpha = 0.6f),
                        RoundedCornerShape(16.dp),
                    )
                    .pointerInput(id) {
                        awaitEachGesture {
                            val down = awaitFirstDown(pass = PointerEventPass.Initial)
                            down.consume()
                            onSelect(id)
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) { ch.consume(); break }
                                val d = ch.positionChange() * currentPos.scale
                                ch.consume()
                                with(density) { onMove(id, d.x.toDp().value, d.y.toDp().value) }
                            }
                        }
                    }
            ),
    ) { content() }
}

@Composable
private fun DPad(modifier: Modifier, size: Dp, haptics: Boolean, onDpad: (Float, Float) -> Unit) {
    val view = LocalView.current
    var dir by remember { mutableStateOf(0 to 0) }

    fun update(nx: Int, ny: Int) {
        if (dir != nx to ny) {
            dir = nx to ny
            onDpad(nx.toFloat(), ny.toFloat())
            if (haptics && (nx != 0 || ny != 0)) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    Box(
        modifier.size(size)
            .drawBehind {
                val c = Offset(this.size.width / 2, this.size.height / 2)
                val r = this.size.minDimension / 2
                drawCircle(Neon.Surface.copy(alpha = 0.55f), r, c)
                drawCircle(Neon.pad.sample(0f).copy(alpha = 0.8f), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                val arm = r * 0.34f
                drawRoundRect(
                    Neon.SurfaceHi, Offset(c.x - arm, c.y - r * 0.82f),
                    androidx.compose.ui.geometry.Size(arm * 2, r * 1.64f),
                    androidx.compose.ui.geometry.CornerRadius(arm * 0.4f),
                )
                drawRoundRect(
                    Neon.SurfaceHi, Offset(c.x - r * 0.82f, c.y - arm),
                    androidx.compose.ui.geometry.Size(r * 1.64f, arm * 2),
                    androidx.compose.ui.geometry.CornerRadius(arm * 0.4f),
                )
                val (dx, dy) = dir
                fun arrow(ax: Int, ay: Int) {
                    val lit = (ax != 0 && ax == dx) || (ay != 0 && ay == dy)
                    val tip = Offset(c.x + ax * r * 0.72f, c.y + ay * r * 0.72f)
                    val base = Offset(c.x + ax * r * 0.5f, c.y + ay * r * 0.5f)
                    val side = Offset(-ay * arm * 0.55f, ax * arm * 0.55f)
                    val p = Path().apply {
                        moveTo(tip.x, tip.y); lineTo(base.x + side.x, base.y + side.y); lineTo(base.x - side.x, base.y - side.y); close()
                    }
                    drawPath(p, if (lit) Neon.pad.sample(1f) else Neon.pad.sample(0f).copy(alpha = 0.7f))
                }
                arrow(0, -1); arrow(0, 1); arrow(-1, 0); arrow(1, 0)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun handle(p: Offset) {
                        val cx = this.size.width / 2f; val cy = this.size.height / 2f
                        val nx = (p.x - cx) / cx; val ny = (p.y - cy) / cy
                        if (hypot(nx, ny) < 0.2f) { update(0, 0); return }
                        val t = 0.38f
                        update(if (nx > t) 1 else if (nx < -t) -1 else 0, if (ny > t) 1 else if (ny < -t) -1 else 0)
                    }
                    handle(down.position); down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        handle(ch.position); ch.consume()
                    }
                    update(0, 0)
                }
            },
    )
}

/** Round button. [turbo] = presses repeatedly (~12 times a second) while held. */
@Composable
private fun FaceButton(
    label: String, size: Dp, color: Color, keyCode: Int, haptics: Boolean, turbo: Boolean,
    onKey: (Int, Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val view = LocalView.current
    val send by rememberUpdatedState(onKey)
    if (turbo) {
        LaunchedEffect(pressed) {
            if (!pressed) return@LaunchedEffect
            try {
                while (true) { send(keyCode, true); delay(42); send(keyCode, false); delay(42) }
            } finally { send(keyCode, false) }
        }
    }
    Box(
        modifier.size(size)
            .background(if (pressed) color.copy(alpha = 0.55f) else Neon.Surface.copy(alpha = 0.6f), CircleShape)
            .border(2.dp, color, CircleShape)
            .pointerInput(keyCode, turbo) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true
                    if (!turbo) send(keyCode, true)
                    if (haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    waitForUpOrCancellation()
                    pressed = false
                    if (!turbo) send(keyCode, false)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (pressed) Neon.Bg else color, fontWeight = FontWeight.ExtraBold,
            fontSize = (size.value * (if (label.length > 1) 0.28f else 0.36f)).sp)
    }
}

@Composable
private fun PillButton(label: String, keyCode: Int, haptics: Boolean, onKey: (Int, Boolean) -> Unit, minWidth: Dp, height: Dp) {
    var pressed by remember { mutableStateOf(false) }
    val view = LocalView.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.height(height).widthIn(min = minWidth)
            .background(if (pressed) Neon.pad.sample(0f).copy(alpha = 0.5f) else Neon.Surface.copy(alpha = 0.6f), shape)
            .border(1.5.dp, Neon.pad.sample(0f), shape)
            .pointerInput(keyCode) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true; onKey(keyCode, true)
                    if (haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    waitForUpOrCancellation()
                    pressed = false; onKey(keyCode, false)
                }
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Neon.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun IconPad(
    icon: ImageVector, active: Boolean, haptics: Boolean,
    tap: (() -> Unit)? = null, hold: ((Boolean) -> Unit)? = null,
    activeColor: Color = Neon.pad.sample(1f),
) {
    var pressed by remember { mutableStateOf(false) }
    val view = LocalView.current
    val lit = pressed || active
    val onTap by rememberUpdatedState(tap)
    val onHold by rememberUpdatedState(hold)
    Box(
        Modifier.size(42.dp)
            .background(if (lit) activeColor.copy(alpha = 0.45f) else Neon.Surface.copy(alpha = 0.6f), CircleShape)
            .border(1.5.dp, if (lit) activeColor else Neon.pad.sample(0f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true; onHold?.invoke(true)
                    if (haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    val up = waitForUpOrCancellation()
                    pressed = false; onHold?.invoke(false)
                    if (up != null) onTap?.invoke()
                }
            },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (lit) Neon.Text else Neon.pad.sample(0f), modifier = Modifier.size(22.dp)) }
}
