package com.neon16.gx.game

import com.neon16.gx.data.FacingLearner
import com.neon16.gx.data.FacingTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FacingTest {
    private val rnd = Random(3)
    private val size = 65536
    private val flag = 0x1234       // the game's real "which side" byte
    private val posHi = 0x2000      // player X position: matches in the samples by chance

    /** Fake RAM: noise everywhere, a facing flag, a position byte and a never-changing area. */
    private fun ram(onLeft: Boolean, x: Int): ByteArray {
        val r = ByteArray(size) { if (it < 0x1000) 7 else rnd.nextInt(256).toByte() }
        r[flag] = if (onLeft) 0 else 1
        r[posHi] = (x / 256).toByte()
        return r
    }

    @Test fun learnsTheFlagAndFollowsIt() {
        val l = FacingLearner()
        listOf(80, 120, 200).forEach { l.add(ram(true, it), true) }        // left side: x < 256
        listOf(300, 400, 450).forEach { l.add(ram(false, it), false) }     // right side: x >= 256
        val c = l.candidates()
        assertTrue("flag found", c.any { it.addr == flag })
        assertTrue("noise filtered: ${c.size}", c.size < 20)
        assertEquals("flags first", flag, c.first().addr)

        val t = FacingTracker(c)
        var last: Boolean? = null
        // Players moving all over; the position byte stops matching, the flag keeps working.
        repeat(200) { i ->
            val onLeft = (i / 25) % 2 == 0
            val x = rnd.nextInt(0, 600)
            val res = t.update(ram(onLeft, x), size)
            if (res != null) last = res
            if (i % 25 >= 3) assertEquals("frame $i", onLeft, last)
        }
    }

    @Test fun nothingLearnedWithoutBothSides() {
        val l = FacingLearner()
        l.add(ram(true, 10), true)
        assertTrue(l.candidates().isEmpty())
    }

    @Test fun unknownValuesGiveNoAnswer() {
        val l = FacingLearner()
        l.add(ram(true, 10), true); l.add(ram(true, 20), true)
        l.add(ram(false, 10), false); l.add(ram(false, 20), false)
        val t = FacingTracker(l.candidates())
        val menu = ByteArray(size) { 0x55 }
        assertNull(t.update(menu, size))
        assertNull(t.update(menu, size))
    }
}
