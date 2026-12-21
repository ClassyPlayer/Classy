package com.themoon.y1.navigation

import com.themoon.y1.games.WheelPads
import kotlin.math.abs
import kotlin.math.max

/**
 * The pure parts of [PadWheel] (no Android code), for unit tests.
 * A **position** is half a pad, clockwise from 12 o'clock: 30 a turn on the Y2 (12°), 16 on the Y1 (22.5°)
 * ([WheelPads.geometry]).
 */
object PadDecoder {
    val POSITIONS: Int get() = 2 * WheelPads.PADS
    const val NONE = -1
    private const val MULTI = -2

    /** Position of each mask with one group of pads; [NONE] for 0, [MULTI] for two or more groups; for [pads] pads. */
    private class Table(val pads: Int) {
        val positions = IntArray(1 shl pads).also { t ->
            val scratch = IntArray(pads)
            t[0] = NONE
            for (mask in 1 until t.size) t[mask] = if (groups(mask, scratch) == 1) centre(mask) else MULTI
        }
    }

    @Volatile
    private var cached: Table? = null

    /** The table of the wheel now; made again only when the wheel changes (tests). */
    private val table: IntArray
        get() {
            val pads = WheelPads.PADS
            cached?.let { if (it.pads == pads) return it.positions }
            return Table(pads).also { cached = it }.positions
        }

    /** Makes the table now (one time, ~32 K masks on the Y2), so that the first read of a touch does not wait for it. */
    fun prepare() {
        table.size
    }

    /** The position of a group of pads (its circular centre, to the nearest position). */
    fun centre(group: Int): Int {
        val turns = WheelPads.turns(group) ?: return NONE
        return WheelPads.position(turns, POSITIONS)
    }

    /**
     * Splits [mask] into groups of neighbouring pads (a gap of one pad joins, as in a press) in [out]; returns the
     * count. No allocation.
     */
    fun groups(mask: Int, out: IntArray): Int {
        val n = WheelPads.PADS
        if (mask == 0) return 0
        fun bit(i: Int) = mask shr ((i % n + n) % n) and 1
        // A group ends at two pads with no finger; with no such place, all pads are one group
        var start = -1
        for (i in 0 until n) if (bit(i) == 0 && bit(i + 1) == 0) {
            start = (i + 2) % n
            break
        }
        if (start < 0) {
            out[0] = mask
            return 1
        }
        var count = 0
        var cur = 0
        var zeros = 0
        for (k in 0 until n) {
            val i = (start + k) % n
            if (bit(i) == 1) {
                cur = cur or (1 shl i)
                zeros = 0
            } else if (++zeros >= 2 && cur != 0) {
                out[count++] = cur
                cur = 0
            }
        }
        if (cur != 0) out[count++] = cur
        return count
    }

    /** The shortest way from position [from] to [to]: -14..15 on the Y2, -7..8 on the Y1. */
    fun shortest(from: Int, to: Int): Int = WheelPads.shortest(from, to, POSITIONS)

    /** Decodes masks on one thread (it keeps a scratch array and the group count of the last mask). */
    class Reader {
        /** At most one group for each two pads: enough for the 15 pads of the Y2. */
        private val scratch = IntArray(16)

        /** The pad groups of the last mask (1 with one finger, 2+ with two fingers or a resting part of the thumb). */
        var lastGroups = 0
            private set

        /**
         * The position of the finger in [mask], or [NONE]. With two or more groups: the group nearest to [near]
         * (the followed position, or [NONE] for the largest group).
         */
        fun read(mask: Int, near: Int): Int {
            val m = mask and WheelPads.MASK
            val v = table[m]
            if (v != MULTI) {
                lastGroups = if (v == NONE) 0 else 1
                return v
            }
            val count = groups(m, scratch)
            lastGroups = count
            var best = NONE
            var bestScore = Int.MAX_VALUE
            for (g in 0 until count) {
                val c = table[scratch[g]].takeIf { it >= 0 } ?: centre(scratch[g])
                if (c < 0) continue
                val score = if (near >= 0) abs(shortest(near, c)) else -Integer.bitCount(scratch[g])
                if (score < bestScore) {
                    bestScore = score
                    best = c
                }
            }
            return best
        }
    }
}

/**
 * Where the thumb is, from the pad signals (Y2 with the Classy wheel firmware, [WheelProc.ANGLE], tools/y2_wheel: the
 * centre of 5 pads): 0..599 clockwise for each turn, finer than the pad mask, on the same grid as the pads (angle =
 * pad × 600 / pads). [PadWheel] then counts in [POSITIONS] positions a turn: 1 for each angle step, 20 for each position
 * of the mask (Y2).
 */
object PadAngle {
    const val STEPS = 600
    const val POSITIONS = 600

    /** The fine position (0 at 12 o'clock, as [PadDecoder]) of [angle], or [PadDecoder.NONE] with no thumb (-1). */
    fun position(angle: Int): Int {
        if (angle !in 0 until STEPS) return PadDecoder.NONE
        return WheelPads.position(WheelPads.padTurns(angle.toDouble() * WheelPads.PADS / STEPS), POSITIONS)
    }
}

/**
 * One thumb on the wheel, from the position of each read ([PadDecoder] or [PadAngle], [positionsPerTurn] a turn): the
 * same for the menus ([PadWheel]) and the games ([com.themoon.y1.games.WheelTracker]).
 * - A read with no thumb is not yet a lift: the mask can drop to 0 for a moment while the thumb slides fast. The lift
 *   comes after [LIFT_MS] with no thumb.
 * - A change of more than [jump] positions between two reads is another finger (or the thumb came back somewhere
 *   else): the follow starts again there, with no move ([RESTART]). A longer read gap (a GC pause also stops the poll)
 *   allows a longer real move, at most [MAX_TURNS_PER_SECOND]; after a read with no thumb, only [jump].
 * - The followed position stays [dead] positions behind the thumb (a dead band): a thumb that rocks that much moves
 *   nothing. With the mask, 1 (half a pad): a thumb between two pads makes the mask flicker between them.
 */
class PadFollower(val positionsPerTurn: Int, private val dead: Int, private val jump: Int) {
    var touching = false
        private set
    /** The last position read in this touch. */
    var raw = PadDecoder.NONE
        private set
    /** The followed position since the touch (or the restart), unwrapped: clockwise positive. */
    var followed = 0
        private set
    /** The followed position on the wheel, 0 until [positionsPerTurn] (0 at 12 o'clock). */
    val position: Int get() = (start + followed).mod(positionsPerTurn)
    /** The last read had no thumb (in a touch): it can be the start of a lift. */
    var afterZero = false
        private set
    /** The move of the last [MOVE] (signed positions). */
    var step = 0
        private set

    private var start = 0
    private var rawU = 0
    private var lastSeenMs = 0L
    private var lastReadMs = 0L

    /** One read: [pos] (or [PadDecoder.NONE]) at [nowMs]. Returns [IDLE], [TOUCH], [RESTART], [MOVE] or [LIFT]. */
    fun read(pos: Int, nowMs: Long): Int {
        val gap = nowMs - lastReadMs
        lastReadMs = nowMs
        if (pos == PadDecoder.NONE) {
            if (!touching) return IDLE
            afterZero = true
            if (nowMs - lastSeenMs < LIFT_MS) return IDLE
            touching = false
            return LIFT
        }
        lastSeenMs = nowMs
        val wasAfterZero = afterZero
        afterZero = false
        if (!touching) {
            touching = true
            follow(pos)
            return TOUCH
        }
        val d = WheelPads.shortest(raw, pos, positionsPerTurn)
        val limit = if (wasAfterZero) jump
        else max(jump, (MAX_TURNS_PER_SECOND * positionsPerTurn * gap / 1000.0).toInt())
        if (abs(d) > limit) {
            follow(pos)
            return RESTART
        }
        raw = pos
        rawU += d
        val diff = rawU - followed
        if (abs(diff) <= dead) return IDLE
        step = diff - dead * Integer.signum(diff)
        followed += step
        return MOVE
    }

    /** No thumb now (the poll stops): the next read with a thumb is a new touch. */
    fun reset() {
        touching = false
        afterZero = false
        raw = PadDecoder.NONE
    }

    private fun follow(pos: Int) {
        raw = pos
        start = pos
        rawU = 0
        followed = 0
    }

    companion object {
        /** No move (or no thumb, or not yet a lift). */
        const val IDLE = 0
        /** A new touch, at [raw]. */
        const val TOUCH = 1
        /** Another finger, or a jump: the follow starts again at [raw], with no move. */
        const val RESTART = 2
        /** The followed position moved by [step]. */
        const val MOVE = 3
        /** The thumb lifted ([LIFT_MS] with no thumb). */
        const val LIFT = 4
        const val LIFT_MS = 60L
        /** The fastest thumb (turns a second). */
        const val MAX_TURNS_PER_SECOND = 4.0
    }
}

/**
 * Whole positions to rows: each row needs exactly [k] positions in one direction. The count starts again at each
 * touch ([reset]) and at each reversal, so the first row of a touch or of a reversal always needs the same travel.
 */
class RowCounter {
    private var ticks = 0
    private var dir = 0

    fun reset() {
        ticks = 0
        dir = 0
    }

    /** Adds [positions] (signed); returns the whole rows (signed) for [k] positions a row. */
    fun add(positions: Int, k: Int): Int {
        if (positions == 0 || k <= 0) return 0
        val s = Integer.signum(positions)
        if (s != dir) {
            ticks = 0
            dir = s
        }
        ticks += positions
        val rows = ticks / k
        ticks -= rows * k
        return rows
    }
}

/**
 * Wheel speed from the times of the position changes (the M/T method of encoders): positions between the first and
 * the last change in a window, over the time between them. The error is one chip frame (~10 ms), not one position as
 * with a fixed window. When no change comes for longer than the last interval, the speed is at most one step over
 * that time (the thumb slows down). No allocation.
 */
class PadSpeed(
    private val positionsPerTurn: Int = PadDecoder.POSITIONS,
    /** The smallest change of the position (3 with [PadAngle]). */
    private val stepPositions: Int = 1,
) {
    private val times = LongArray(64)
    private val places = IntArray(64)
    private var count = 0
    private var head = 0

    fun reset() {
        count = 0
    }

    /** The followed position (unwrapped) changed to [place] at [timeMs]. */
    fun change(timeMs: Long, place: Int) {
        times[head] = timeMs
        places[head] = place
        head = (head + 1) % times.size
        if (count < times.size) count++
    }

    /**
     * Turns a second (clockwise positive) over the changes in the last [windowMs] before [nowMs]; 0 when those
     * changes span less than [minSpanMs].
     */
    fun turnsPerSecond(nowMs: Long, windowMs: Long, minSpanMs: Long): Double {
        if (count < 2) return 0.0
        val last = (head - 1 + times.size) % times.size
        var first = last
        var steps = 0
        while (steps < count - 1) {
            val prev = (first - 1 + times.size) % times.size
            if (times[prev] < nowMs - windowMs) break
            first = prev
            steps++
        }
        val span = times[last] - times[first]
        if (steps == 0 || span < minSpanMs || span <= 0) return 0.0
        var v = (places[last] - places[first]).toDouble() / positionsPerTurn * 1000.0 / span
        val since = nowMs - times[last]
        if (since > span / steps) {
            val cap = stepPositions * 1000.0 / positionsPerTurn / since
            if (abs(v) > cap) v = Math.signum(v) * cap
        }
        return v
    }
}

/**
 * Settings → Click Wheel → Wheel Mode: Classic (0, the wheel's step keys), Smooth (1), Quick (2), or Fine (3, needs
 * the controller's own angle [WheelProc.ANGLE]). Defaults to Fine when the angle is available, falling back to Smooth
 * otherwise (Y1, unrooted Y2, unknown kernel, or before the angle module loads).
 */
object WheelMode {
    val LABELS = arrayOf("Classic", "Smooth", "Quick", "Fine")
    const val FALLBACK = 1
    const val FINE = 3
    const val DEFAULT = FINE

    /** The labels shown in Settings for a player with ([hasAngle] = true) or without the controller's angle. */
    fun labels(hasAngle: Boolean): Array<String> = if (hasAngle) LABELS else LABELS.copyOfRange(0, FINE)

    /** Resolves a stored [com.themoon.y1.Prefs.WHEEL_MODE] value for a player with or without the angle. */
    fun resolve(stored: Int, hasAngle: Boolean): Int {
        val count = if (hasAngle) LABELS.size else FINE
        return if (stored in 0 until count) stored else FALLBACK
    }

    /** True when the effective mode is Fine (its lists never loop round an end). */
    fun isFine(stored: Int, hasAngle: Boolean): Boolean = resolve(stored, hasAngle) == FINE
}
