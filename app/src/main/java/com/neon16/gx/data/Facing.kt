package com.neon16.gx.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Automatic facing for move buttons.
 *
 * The emulator can't know which side your fighter is on, so the user teaches it: a few memory
 * snapshots taken while standing on the left and a few on the right. Bytes that hold one value in
 * every "left" snapshot and another value in every "right" one are where the game keeps the side
 * (usually a facing flag). While playing those bytes are read and vote.
 */
data class FacingCandidate(val addr: Int, val onLeft: Byte, val onRight: Byte)

data class FacingProfile(
    val candidates: List<FacingCandidate> = emptyList(),
    val auto: Boolean = false,
    val flipKey: Int = -1,          // gamepad button that flips by hand, -1 = none
) {
    val learned get() = candidates.isNotEmpty()
}

object FacingStore {
    private fun file(context: Context, gameKey: String) =
        File(File(context.filesDir, "facing").apply { mkdirs() }, "$gameKey.json")

    fun load(context: Context, gameKey: String): FacingProfile = runCatching {
        val o = JSONObject(file(context, gameKey).readText())
        val arr = o.optJSONArray("c") ?: JSONArray()
        FacingProfile(
            candidates = (0 until arr.length()).map { i ->
                val c = arr.getJSONArray(i)
                FacingCandidate(c.getInt(0), c.getInt(1).toByte(), c.getInt(2).toByte())
            },
            auto = o.optBoolean("auto", false),
            flipKey = o.optInt("flip", -1),
        )
    }.getOrDefault(FacingProfile())

    fun save(context: Context, gameKey: String, p: FacingProfile) {
        val arr = JSONArray()
        p.candidates.forEach { arr.put(JSONArray().put(it.addr).put(it.onLeft.toInt()).put(it.onRight.toInt())) }
        runCatching {
            file(context, gameKey).writeText(JSONObject().put("c", arr).put("auto", p.auto).put("flip", p.flipKey).toString())
        }
    }
}

/** Collects labelled memory snapshots and finds the bytes that tell the two sides apart. */
class FacingLearner {
    private val left = mutableListOf<ByteArray>()
    private val right = mutableListOf<ByteArray>()
    val leftCount get() = left.size
    val rightCount get() = right.size

    fun add(snapshot: ByteArray, playerOnLeft: Boolean) {
        if (playerOnLeft) left += snapshot.copyOf() else right += snapshot.copyOf()
    }

    fun candidates(limit: Int = MAX_CANDIDATES): List<FacingCandidate> {
        if (left.isEmpty() || right.isEmpty()) return emptyList()
        val n = (left + right).minOf { it.size }
        val out = mutableListOf<FacingCandidate>()
        addr@ for (i in 0 until n) {
            val a = left[0][i]
            val b = right[0][i]
            if (a == b) continue
            for (s in left) if (s[i] != a) continue@addr
            for (s in right) if (s[i] != b) continue@addr
            out += FacingCandidate(i, a, b)
        }
        // Flags (two small, "boolean-like" values) first: they are the most trustworthy.
        return out.sortedBy { flagScore(it) }.take(limit)
    }

    private fun flagScore(c: FacingCandidate): Int {
        val l = c.onLeft.toInt() and 0xFF
        val r = c.onRight.toInt() and 0xFF
        val small = if (maxOf(l, r) <= 2) 0 else if (l xor r == 0x80 || l xor r == 0x01 || l xor r == 0xFF) 1 else 2
        return small
    }

    companion object {
        const val MAX_CANDIDATES = 256
    }
}

/**
 * Reads the learned bytes during play and decides the side. Bytes that often show values other
 * than their two learned ones (positions, timers that only matched by chance) lose their vote.
 */
class FacingTracker(candidates: List<FacingCandidate>) {
    private class Stat(val c: FacingCandidate) { var seen = 0; var misses = 0 }
    private val stats = candidates.map { Stat(it) }
    private var pending: Boolean? = null

    /** Returns true = player on the left, false = on the right, null = can't tell (menus, round intro…). */
    fun update(mem: ByteArray, len: Int): Boolean? {
        var leftW = 0.0
        var rightW = 0.0
        for (s in stats) {
            if (s.c.addr >= len) continue
            val v = mem[s.c.addr]
            s.seen++
            when (v) {
                s.c.onLeft -> leftW += weight(s)
                s.c.onRight -> rightW += weight(s)
                else -> s.misses++
            }
        }
        val total = leftW + rightW
        if (total <= 0.0) return null
        val vote = when {
            leftW >= total * 0.7 -> true
            rightW >= total * 0.7 -> false
            else -> null
        } ?: return null
        // Two readings in a row before switching, so one odd frame doesn't flip the moves.
        return if (pending == vote) vote else { pending = vote; null }
    }

    private fun weight(s: Stat): Double {
        if (s.seen < 10) return 1.0
        val missRate = s.misses.toDouble() / s.seen
        return when {
            missRate < 0.02 -> 4.0
            missRate < 0.10 -> 1.0
            missRate < 0.30 -> 0.2
            else -> 0.0
        }
    }

    /** The user flipped by hand: the bytes that disagree with that are wrong. */
    fun correct(mem: ByteArray, len: Int, playerOnLeft: Boolean) {
        for (s in stats) {
            if (s.c.addr >= len) continue
            val expected = if (playerOnLeft) s.c.onLeft else s.c.onRight
            if (mem[s.c.addr] != expected) { s.seen += 20; s.misses += 20 }
        }
        pending = playerOnLeft
    }
}
