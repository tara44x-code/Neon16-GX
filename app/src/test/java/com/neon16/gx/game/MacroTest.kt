package com.neon16.gx.game

import android.view.KeyEvent
import com.neon16.gx.data.GameSystem
import com.neon16.gx.data.MDir
import com.neon16.gx.data.Macro
import com.neon16.gx.data.MkAction
import com.neon16.gx.data.MkLayout
import com.neon16.gx.data.Umk3Presets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MacroTest {
    private val snes = GameSystem.SNES
    private val md = GameSystem.GENESIS

    @Test fun everyPresetParsesOnBothConsoles() {
        for (sys in listOf(snes, md)) for (f in Umk3Presets.fighters) for (m in f.moves) {
            val steps = MkLayout.parse(sys, m.cmd)
            assertTrue("${f.name} ${m.name}", steps.isNotEmpty())
        }
    }

    @Test fun everyPresetIsWellFormed() {
        val actions = MkAction.entries.map { it.name }.toSet()
        for (f in Umk3Presets.fighters) {
            val names = f.moves.map { it.name }
            assertEquals("${f.name}: duplicate move names", names.size, names.toSet().size)
            for (mv in f.moves) for (tok in mv.cmd.trim().split(Regex("[\\s,]+"))) {
                val body = tok.removePrefix("[").removePrefix("]").substringBefore('~')
                if (tok.startsWith("[") || tok.startsWith("]")) { assertTrue("${f.name} ${mv.name}: $tok", body in actions); continue }
                for (part in body.split('+')) assertTrue(
                    "${f.name} ${mv.name}: bad token $tok",
                    part in actions || (part.isNotEmpty() && part.all { it in "UDFB" }),
                )
            }
        }
        assertEquals(24, Umk3Presets.fighters.size)
        assertTrue(Umk3Presets.fighters.sumOf { f -> f.moves.count { it.cat == Umk3Presets.Cat.BRUTALITY } } == 24)
    }

    @Test fun brutalityHasElevenHitsSlowEnough() {
        val sc = Umk3Presets.fighters.first { it.name == "Scorpion" }.moves.first { it.cat == Umk3Presets.Cat.BRUTALITY }
        val steps = MkLayout.parse(snes, sc.cmd, sc.cat.gapMs)
        assertEquals(11, steps.size)
        assertTrue(steps.all { it.gapMs == 117 })
    }

    @Test fun everyPresetLeavesNothingPressed() {
        for (f in Umk3Presets.fighters) for (mv in f.moves) {
            val ev = run(Macro(name = "t", steps = MkLayout.parse(snes, mv.cmd), speed = 4f), true)
            ev.filter { it[0] == '+' || it[0] == '-' }.groupBy { it.drop(1) }.forEach { (k, l) ->
                assertEquals("${f.name} ${mv.name} key $k", l.count { it[0] == '+' }, l.count { it[0] == '-' })
            }
            assertEquals("${f.name} ${mv.name}", "d0,0", ev.last { it.startsWith("d") })
        }
    }

    @Test fun holdBlockFatality() {
        val bl = MkLayout.keyCode(snes, MkAction.BL)
        val hk = MkLayout.keyCode(snes, MkAction.HK)
        val s = MkLayout.parse(snes, "[BL D D U ]BL HK")
        assertEquals(4, s.size)
        assertEquals(setOf(MDir.DOWN), s[0].dirs)
        assertEquals(setOf(bl), s[0].held)
        assertEquals(setOf(bl), s[2].held)
        assertEquals(setOf(MDir.UP), s[2].dirs)
        assertEquals(setOf(hk), s[3].taps)
        assertTrue(s[3].held.isEmpty())
    }

    @Test fun genesisLayout() {
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, MkLayout.keyCode(md, MkAction.LP))
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, MkLayout.keyCode(md, MkAction.BL))
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, MkLayout.keyCode(snes, MkAction.HP))
    }

    private class Log { val events = mutableListOf<String>() }

    private fun run(macro: Macro, facingRight: Boolean): List<String> {
        val log = Log()
        val done = CountDownLatch(1)
        val p = MacroPlayer(
            sendKey = { c, d -> synchronized(log) { log.events += (if (d) "+" else "-") + c } },
            sendDpad = { x, y -> synchronized(log) { log.events += "d${x.toInt()},${y.toInt()}" } },
            facingRight = { facingRight },
        )
        p.play(macro) { done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        return synchronized(log) { log.events.toList() }
    }

    @Test fun playerHoldsBlockThroughDirections() {
        val bl = MkLayout.keyCode(snes, MkAction.BL)
        val ev = run(Macro(name = "t", steps = MkLayout.parse(snes, "[BL D D U ]BL HK"), speed = 4f), true)
        assertEquals(1, ev.count { it == "+$bl" })
        val release = ev.indexOf("-$bl")
        assertTrue(release > ev.indexOf("d0,-1"))
        assertTrue(ev.count { it == "d0,1" } == 2)
        // nothing stays pressed at the end
        val keys = ev.filter { it[0] == '+' || it[0] == '-' }.groupBy { it.drop(1) }
        keys.forEach { (k, l) -> assertEquals("key $k", l.count { it[0] == '+' }, l.count { it[0] == '-' }) }
    }

    @Test fun facingFlipsForwardBack() {
        val m = Macro(name = "t", steps = MkLayout.parse(snes, "F B"), speed = 4f)
        val right = run(m, true).filter { it.startsWith("d") && it != "d0,0" }
        val left = run(m, false).filter { it.startsWith("d") && it != "d0,0" }
        assertEquals(listOf("d1,0", "d-1,0"), right)
        assertEquals(listOf("d-1,0", "d1,0"), left)
    }

    @Test fun recorderMakesSteps() {
        val lp = KeyEvent.KEYCODE_BUTTON_B
        val r = MacroRecorder(facingRight = false)
        r.dpad(0f, 1f); Thread.sleep(40)
        r.dpad(1f, 0f); Thread.sleep(40)        // stick right while facing left = BACK
        r.dpad(0f, 0f); r.key(lp, true); Thread.sleep(40)
        r.key(lp, false); Thread.sleep(40)
        val s = r.steps()
        assertEquals(3, s.size)
        assertEquals(setOf(MDir.DOWN), s[0].dirs)
        assertEquals(setOf(MDir.BACK), s[1].dirs)
        assertEquals(setOf(lp), s[2].taps)
    }
}
