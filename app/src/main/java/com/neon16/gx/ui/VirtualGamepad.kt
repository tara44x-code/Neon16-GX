package com.neon16.gx.ui

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neon16.gx.core.PadButton

typealias KeySink = (action: Int, keyCode: Int) -> Unit

/**
 * Full-screen touch controller overlay. Multitouch: every button and the D-pad track their own
 * pointer, so diagonals + jump + run work at the same time.
 */
@Composable
fun VirtualGamepad(
    faceButtons: List<PadButton>,
    shoulders: Boolean,
    accent: Color,
    opacity: Float,
    vibrate: Boolean,
    onKey: KeySink,
    modifier: Modifier = Modifier,
    topCenter: @Composable BoxScope.() -> Unit = {},
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier.fillMaxSize().alpha(opacity).padding(18.dp)) {
            DPad(160.dp, accent, vibrate, onKey, Modifier.align(Alignment.BottomStart))
            FaceCluster(faceButtons, accent, vibrate, onKey, Modifier.align(Alignment.BottomEnd))
            if (shoulders) {
                PadKey("L", KeyEvent.KEYCODE_BUTTON_L1, accent, vibrate, onKey, Modifier.align(Alignment.TopStart), 86.dp, 44.dp, RoundedCornerShape(14.dp))
                PadKey("R", KeyEvent.KEYCODE_BUTTON_R1, accent, vibrate, onKey, Modifier.align(Alignment.TopEnd), 86.dp, 44.dp, RoundedCornerShape(14.dp))
            }
            Row(Modifier.align(Alignment.BottomCenter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PadKey("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, accent, vibrate, onKey, Modifier, 78.dp, 30.dp, RoundedCornerShape(15.dp))
                PadKey("START", KeyEvent.KEYCODE_BUTTON_START, accent, vibrate, onKey, Modifier, 78.dp, 30.dp, RoundedCornerShape(15.dp))
            }
            topCenter()
        }
    }
}

@Composable
private fun FaceCluster(buttons: List<PadButton>, accent: Color, vibrate: Boolean, onKey: KeySink, modifier: Modifier) {
    val btn = 62.dp
    val box = 180.dp
    val colors = listOf(Color(0xFFFF1744), Color(0xFFFFD700), Color(0xFF2979FF), Color(0xFF39FF14))
    Box(modifier.size(box)) {
        // Offsets are from the top-left of the cluster box.
        val positions: List<Pair<Dp, Dp>> = when (buttons.size) {
            4 -> listOf(118.dp to 59.dp, 59.dp to 118.dp, 59.dp to 0.dp, 0.dp to 59.dp) // right, bottom, top, left
            3 -> listOf(118.dp to 40.dp, 59.dp to 80.dp, 0.dp to 118.dp)                // C, B, A on an arc
            2 -> listOf(110.dp to 50.dp, 20.dp to 100.dp)                               // A upper-right, B lower-left
            else -> buttons.indices.map { (it * 66).dp to 59.dp }
        }
        buttons.forEachIndexed { i, b ->
            val (x, y) = positions.getOrElse(i) { 0.dp to 0.dp }
            PadKey(b.label, b.keyCode, colors[i % colors.size], vibrate, onKey, Modifier.offset(x, y), btn, btn, CircleShape)
        }
    }
}

@Composable
fun PadKey(
    label: String,
    keyCode: Int,
    color: Color,
    vibrate: Boolean,
    onKey: KeySink,
    modifier: Modifier = Modifier,
    width: Dp = 62.dp,
    height: Dp = 62.dp,
    shape: Shape = CircleShape,
) {
    var pressed by remember { mutableStateOf(false) }
    val sink by rememberUpdatedState(onKey)
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .size(width, height)
            .clip(shape)
            .background(color.copy(alpha = if (pressed) .55f else .16f))
            .border(2.dp, color, shape)
            .pointerInput(keyCode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    if (vibrate) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    sink(KeyEvent.ACTION_DOWN, keyCode)
                    waitForUpOrCancellation()
                    pressed = false
                    sink(KeyEvent.ACTION_UP, keyCode)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (label.length > 2) 11.sp else 20.sp)
    }
}

@Composable
fun DPad(size: Dp, color: Color, vibrate: Boolean, onKey: KeySink, modifier: Modifier = Modifier) {
    var active by remember { mutableStateOf(emptySet<Int>()) }
    val sink by rememberUpdatedState(onKey)
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .size(size)
            .pointerInput(Unit) {
                var current = emptySet<Int>()
                fun update(next: Set<Int>) {
                    (current - next).forEach { sink(KeyEvent.ACTION_UP, it) }
                    val added = next - current
                    added.forEach { sink(KeyEvent.ACTION_DOWN, it) }
                    if (added.isNotEmpty() && vibrate) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    current = next
                    active = next
                }
                fun directions(p: Offset): Set<Int> {
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    val dx = (p.x - cx) / cx
                    val dy = (p.y - cy) / cy
                    if (dx * dx + dy * dy < 0.04f) return emptySet()
                    val out = mutableSetOf<Int>()
                    if (dx < -0.38f) out += KeyEvent.KEYCODE_DPAD_LEFT
                    if (dx > 0.38f) out += KeyEvent.KEYCODE_DPAD_RIGHT
                    if (dy < -0.38f) out += KeyEvent.KEYCODE_DPAD_UP
                    if (dy > 0.38f) out += KeyEvent.KEYCODE_DPAD_DOWN
                    return out
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    update(directions(down.position))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        update(directions(change.position))
                        change.consume()
                    }
                    update(emptySet())
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val arm = w / 3f
            val r = CornerRadius(14f, 14f)
            fun seg(x: Float, y: Float, on: Boolean) {
                drawRoundRect(color.copy(alpha = if (on) .6f else .16f), Offset(x, y), Size(arm, arm), r)
                drawRoundRect(color, Offset(x, y), Size(arm, arm), r, style = Stroke(4f))
            }
            seg(arm, 0f, KeyEvent.KEYCODE_DPAD_UP in active)
            seg(arm, 2 * arm, KeyEvent.KEYCODE_DPAD_DOWN in active)
            seg(0f, arm, KeyEvent.KEYCODE_DPAD_LEFT in active)
            seg(2 * arm, arm, KeyEvent.KEYCODE_DPAD_RIGHT in active)
            drawRoundRect(color.copy(alpha = .12f), Offset(arm, arm), Size(arm, arm), r)
        }
    }
}
