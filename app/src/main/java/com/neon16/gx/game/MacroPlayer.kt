package com.neon16.gx.game

import com.neon16.gx.data.MDir
import com.neon16.gx.data.Macro
import com.neon16.gx.data.MacroStep
import kotlin.math.roundToLong

/**
 * Plays a [Macro] on its own thread with real timings, as if the player pressed everything by
 * hand. Forward/back follow [facingRight]. Starting a new macro stops the one playing.
 */
class MacroPlayer(
    private val sendKey: (keyCode: Int, pressed: Boolean) -> Unit,
    private val sendDpad: (x: Float, y: Float) -> Unit,
    private val facingRight: () -> Boolean,
) {
    @Volatile private var generation = 0
    @Volatile var playing: String? = null
        private set

    fun play(macro: Macro, onDone: () -> Unit = {}) {
        val gen = ++generation
        playing = macro.id
        Thread({
            val pressed = mutableSetOf<Int>()
            val speed = macro.speed.coerceIn(0.25f, 4f)
            fun pause(ms: Int) = Thread.sleep((ms / speed).roundToLong().coerceAtLeast(1))
            fun alive() = gen == generation
            try {
                for ((i, s) in macro.steps.withIndex()) {
                    if (!alive()) break
                    val next = macro.steps.getOrNull(i + 1)
                    val target = s.taps + s.held
                    (pressed - target).forEach { sendKey(it, false) }
                    (target - pressed).forEach { sendKey(it, true) }
                    pressed.clear(); pressed += target
                    dpad(s.dirs)
                    pause(s.holdMs.coerceAtLeast(17))
                    // Between steps: stick back to the middle, keep only what the next step still holds.
                    val keep = s.held intersect (next?.held ?: emptySet())
                    (pressed - keep).forEach { sendKey(it, false) }
                    pressed.retainAll(keep)
                    sendDpad(0f, 0f)
                    // A button pressed again right away needs at least one frame up.
                    val gap = if (next != null && (next.taps intersect target).isNotEmpty()) maxOf(s.gapMs, 34) else s.gapMs
                    if (gap > 0) pause(gap)
                }
            } catch (_: InterruptedException) {
            } finally {
                pressed.forEach { sendKey(it, false) }
                sendDpad(0f, 0f)
                if (gen == generation) { playing = null; onDone() }
            }
        }, "macro-${macro.id}").apply { isDaemon = true }.start()
    }

    fun stop() { generation++; playing = null }

    private fun dpad(dirs: Set<MDir>) {
        val forward = if (facingRight()) 1f else -1f
        var x = 0f; var y = 0f
        if (MDir.FORWARD in dirs) x += forward
        if (MDir.BACK in dirs) x -= forward
        if (MDir.UP in dirs) y -= 1f
        if (MDir.DOWN in dirs) y += 1f
        sendDpad(x, y)
    }
}

/**
 * Records what the player does on the touch pad and turns it into steps: each change of the
 * pressed buttons / direction starts a step; a button kept down over several steps becomes "held".
 */
class MacroRecorder(private val facingRight: Boolean) {
    private data class Snap(val t: Long, val x: Int, val y: Int, val keys: Set<Int>)

    private val snaps = mutableListOf<Snap>()
    private var x = 0
    private var y = 0
    private val keys = linkedSetOf<Int>()

    @Synchronized fun key(code: Int, pressed: Boolean) { if (pressed) keys += code else keys -= code; snap() }
    @Synchronized fun dpad(nx: Float, ny: Float) { x = nx.compareTo(0f); y = ny.compareTo(0f); snap() }

    private fun snap() {
        val now = System.nanoTime() / 1_000_000
        val last = snaps.lastOrNull()
        if (last != null && last.x == x && last.y == y && last.keys == keys) return
        snaps += Snap(now, x, y, keys.toSet())
    }

    @Synchronized fun steps(): List<MacroStep> {
        val end = System.nanoTime() / 1_000_000
        // Segments of constant input.
        data class Seg(val dirs: Set<MDir>, val keys: Set<Int>, val ms: Int)
        val segs = snaps.mapIndexed { i, s ->
            val until = snaps.getOrNull(i + 1)?.t ?: end
            val dirs = buildSet {
                val fwd = if (facingRight) 1 else -1
                if (s.x == fwd) add(MDir.FORWARD) else if (s.x == -fwd) add(MDir.BACK)
                if (s.y < 0) add(MDir.UP) else if (s.y > 0) add(MDir.DOWN)
            }
            Seg(dirs, s.keys, (until - s.t).toInt())
        }.dropWhile { it.dirs.isEmpty() && it.keys.isEmpty() }

        val out = mutableListOf<MacroStep>()
        for ((i, seg) in segs.withIndex()) {
            if (seg.dirs.isEmpty() && seg.keys.isEmpty()) {
                // Neutral time = pause after the previous step (ignore the long tail at the end).
                if (out.isNotEmpty() && i != segs.lastIndex) {
                    val p = out.removeAt(out.lastIndex)
                    out += p.copy(gapMs = (p.gapMs + seg.ms).coerceAtMost(2000))
                }
                continue
            }
            val prevKeys = segs.getOrNull(i - 1)?.keys.orEmpty()
            val nextKeys = segs.getOrNull(i + 1)?.keys.orEmpty()
            val held = seg.keys.filter { it in prevKeys || it in nextKeys }.toSet()
            out += MacroStep(seg.dirs, seg.keys - held, held, seg.ms.coerceIn(17, 5000), 0)
        }
        return out
    }
}
