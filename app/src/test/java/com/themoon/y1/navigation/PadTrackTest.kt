package com.themoon.y1.navigation

import com.themoon.y1.games.WheelPads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PadTrackTest {
    private fun pads(vararg p: Int) = p.fold(0) { m, i -> m or (1 shl i) }

    @Test
    fun knownPositions() {
        val r = PadDecoder.Reader()
        // The even grid: Menu (12 o'clock) is pad 3.75. Half a pad = one position; each half pad is half way between
        // two positions, and rounds up
        assertEquals(0, r.read(pads(3, 4), PadDecoder.NONE))
        assertEquals(1, r.read(pads(4), PadDecoder.NONE))
        assertEquals(2, r.read(pads(4, 5), PadDecoder.NONE))
        assertEquals(3, r.read(pads(4, 5, 6), PadDecoder.NONE))
        assertEquals(29, r.read(pads(3), PadDecoder.NONE))
        // Next (3 o'clock) is pad 7.5: position 7.5 of 30
        assertEquals(8, r.read(pads(7, 8), PadDecoder.NONE))
        // Play/Pause (6 o'clock) is pad 11.25
        assertEquals(PadDecoder.POSITIONS / 2, r.read(pads(11), PadDecoder.NONE))
        assertEquals(16, r.read(pads(11, 12), PadDecoder.NONE))
        // Pad 15 is next to pad 1 (bits 14 and 0): 14.5, just before Previous (9 o'clock, pad 15)
        assertEquals(22, r.read(pads(14, 0), PadDecoder.NONE))
        assertEquals(23, r.read(pads(0), PadDecoder.NONE))
        assertEquals(PadDecoder.NONE, r.read(0, PadDecoder.NONE))
    }

    @Test
    fun eachHalfPadIsOnePosition() {
        // On the even grid, a slow clockwise turn (pad, pad pair, pad...) moves one position at each change
        val r = PadDecoder.Reader()
        var last = r.read(pads(0), PadDecoder.NONE)
        for (step in 1..30) {
            val pad = step / 2 % 15
            val p = r.read(if (step % 2 == 0) pads(pad) else pads(pad, (pad + 1) % 15), last)
            assertEquals("step $step", 1, PadDecoder.shortest(last, p))
            last = p
        }
    }

    @Test
    fun everyRealTouchHasAPosition() {
        // A thumb covers 1–5 pads. A mask all round the wheel has no centre: no thumb.
        val r = PadDecoder.Reader()
        for (mask in 1 until (1 shl 15)) {
            if (Integer.bitCount(mask) > 5) continue
            val p = r.read(mask, PadDecoder.NONE)
            assertTrue("mask $mask -> $p", p in 0 until PadDecoder.POSITIONS)
        }
    }

    @Test
    fun aGapOfOnePadJoinsTwoGroupsDoNot() {
        val r = PadDecoder.Reader()
        assertEquals(3, r.read(pads(4, 6), PadDecoder.NONE))
        assertEquals(1, r.lastGroups)
        // Two fingers: the group near the followed position, or the largest one
        val two = pads(4, 5, 6, 10)
        // Pad 10: between Next (7.5) and Play/Pause (11.25)
        assertEquals(13, r.read(two, 13))
        assertEquals(2, r.lastGroups)
        assertEquals(3, r.read(two, 1))
        assertEquals(3, r.read(two, PadDecoder.NONE))
    }

    @Test
    fun shortestWay() {
        assertEquals(2, PadDecoder.shortest(29, 1))
        assertEquals(-2, PadDecoder.shortest(1, 29))
        assertEquals(15, PadDecoder.shortest(0, 15))
    }

    @Test
    fun eachRowNeedsTheSamePositions() {
        val c = RowCounter()
        val rows = (1..9).map { c.add(1, 3) }
        assertEquals(listOf(0, 0, 1, 0, 0, 1, 0, 0, 1), rows)
        assertEquals(listOf(0, 1, 0, 1), (1..4).map { c.add(1, 2) })
    }

    @Test
    fun aReversalCountsAgain() {
        val c = RowCounter()
        assertEquals(0, c.add(2, 3))
        // Back: a full row of travel, not the rest of the row before
        assertEquals(0, c.add(-1, 3))
        assertEquals(0, c.add(-1, 3))
        assertEquals(-1, c.add(-1, 3))
    }

    @Test
    fun aNewTouchCountsAgain() {
        val c = RowCounter()
        assertEquals(0, c.add(2, 3))
        c.reset()
        assertEquals(0, c.add(2, 3))
        assertEquals(1, c.add(1, 3))
    }

    @Test
    fun aBurstGivesAllItsRows() {
        assertEquals(5, RowCounter().add(15, 3))
        assertEquals(-7, RowCounter().add(-15, 2))
    }

    @Test
    fun speedFromPositionChanges() {
        val s = PadSpeed()
        // One position each 10 ms (with chip frames of 8–12 ms) = 1/30 turn in 10 ms = 3.33 turns a second
        var t = 0L
        for (i in 1..20) {
            t += if (i % 2 == 0) 8 else 12
            s.change(t, i)
        }
        assertEquals(3.33, s.turnsPerSecond(t, 160, 100), 0.2)
        // Too short a span: no speed yet
        val short = PadSpeed()
        short.change(0, 0)
        short.change(50, 3)
        assertEquals(0.0, short.turnsPerSecond(50, 160, 100), 0.0)
    }

    @Test
    fun aThumbThatStopsSlowsTheSpeed() {
        val s = PadSpeed()
        for (i in 0..15) s.change(i * 10L, i)
        val moving = s.turnsPerSecond(150, 160, 100)
        val stopped = s.turnsPerSecond(300, 400, 100)
        assertTrue("$stopped < $moving", stopped < moving / 4)
    }

    @Test
    fun angleToFinePositions() {
        // The even grid (pad × 600 / 15): Menu 150 (pad 3.75), Next 300, Play/Pause 450, Previous 600 (0)
        assertEquals(0, PadAngle.position(150))
        assertEquals(150, PadAngle.position(300))
        assertEquals(300, PadAngle.position(450))
        assertEquals(450, PadAngle.position(0))
        assertEquals(449, PadAngle.position(599))
        // Each step moves 1 position clockwise, round the whole turn
        for (a in 0 until PadAngle.STEPS) {
            val d = WheelPads.shortest(PadAngle.position(a), PadAngle.position((a + 1) % PadAngle.STEPS), PadAngle.POSITIONS)
            assertEquals("$a", 1, d)
        }
        // No thumb, or a value out of range
        assertEquals(PadDecoder.NONE, PadAngle.position(-1))
        assertEquals(PadDecoder.NONE, PadAngle.position(600))
        assertEquals(PadDecoder.NONE, PadAngle.position(1000))
    }

    @Test
    fun angleShortestWraps() {
        assertEquals(2, WheelPads.shortest(599, 1, PadAngle.POSITIONS))
        assertEquals(-2, WheelPads.shortest(1, 599, PadAngle.POSITIONS))
        assertEquals(300, WheelPads.shortest(0, 300, PadAngle.POSITIONS))
        assertEquals(-299, WheelPads.shortest(0, 301, PadAngle.POSITIONS))
    }

    @Test
    fun speedWithTheAngle() {
        // One turn a second at 600 positions a turn, a change of 3 every 5 ms
        val s = PadSpeed(PadAngle.POSITIONS, 3)
        for (i in 0..40) s.change(i * 5L, i * 3)
        assertEquals(1.0, s.turnsPerSecond(200, 160, 100), 0.05)
    }

    @Test
    fun aRockingThumbMovesNothing() {
        val f = PadFollower(30, dead = 1, jump = 4)
        assertEquals(PadFollower.TOUCH, f.read(10, 0))
        // Between two pads the mask flickers between two positions
        for (i in 1..10) assertEquals(PadFollower.IDLE, f.read(if (i % 2 == 1) 11 else 10, i * 4L))
        // Two positions on: the followed position moves one (it stays one behind)
        assertEquals(PadFollower.MOVE, f.read(12, 44))
        assertEquals(1, f.step)
        assertEquals(11, f.position)
        // Back: the dead band again before it moves
        assertEquals(PadFollower.IDLE, f.read(11, 48))
        assertEquals(PadFollower.IDLE, f.read(10, 52))
        assertEquals(PadFollower.MOVE, f.read(9, 56))
        assertEquals(-1, f.step)
        assertEquals(10, f.position)
    }

    @Test
    fun aMomentWithNoThumbIsNotALift() {
        val f = PadFollower(30, dead = 1, jump = 4)
        f.read(29, 0)
        assertEquals(PadFollower.IDLE, f.read(PadDecoder.NONE, 4))
        assertTrue(f.afterZero)
        // The thumb slid on, across 12 o'clock
        assertEquals(PadFollower.MOVE, f.read(2, 8))
        assertEquals(2, f.step)
        assertEquals(1, f.position)
        assertEquals(PadFollower.IDLE, f.read(PadDecoder.NONE, 12))
        assertEquals(PadFollower.LIFT, f.read(PadDecoder.NONE, 8 + PadFollower.LIFT_MS))
        assertEquals(false, f.touching)
        assertEquals(PadFollower.IDLE, f.read(PadDecoder.NONE, 200))
        assertEquals(PadFollower.TOUCH, f.read(20, 300))
    }

    @Test
    fun aJumpIsAnotherFinger() {
        val f = PadFollower(30, dead = 1, jump = 4)
        f.read(5, 0)
        // After a read with no thumb, more than the jump limit is another finger: no move
        f.read(PadDecoder.NONE, 4)
        assertEquals(PadFollower.RESTART, f.read(10, 8))
        assertEquals(10, f.position)
        assertEquals(0, f.followed)
        // A long read gap (a GC pause) allows a longer real move: 4 turns a second for 100 ms = 12 positions
        assertEquals(PadFollower.MOVE, f.read(20, 108))
        assertEquals(9, f.step)
        assertEquals(PadFollower.RESTART, f.read(10, 112))
    }

    @Test
    fun theAngleFollowerHasItsOwnDeadBand() {
        // The games and the menus get the same follower from PadSource: with the angle, 600 a turn and 3 behind
        val f = PadSource.follower(useAngle = true)
        assertEquals(PadAngle.POSITIONS, f.positionsPerTurn)
        assertEquals(PadFollower.TOUCH, f.read(PadAngle.position(160), 0))
        // A rock of 3 steps moves nothing; one step more moves 1
        assertEquals(PadFollower.IDLE, f.read(PadAngle.position(163), 4))
        assertEquals(PadFollower.MOVE, f.read(PadAngle.position(164), 8))
        assertEquals(1, f.step)
        assertEquals(PadDecoder.POSITIONS, PadSource.follower(useAngle = false).positionsPerTurn)
    }

    @Test
    fun wheelModeDefaultsToFineWithAngleAndFallsBackToSmoothWithout() {
        assertEquals(WheelMode.FINE, WheelMode.DEFAULT)
        assertEquals(WheelMode.FINE, com.themoon.y1.Prefs.WHEEL_MODE.default)
        assertEquals(listOf("Classic", "Smooth", "Quick", "Fine"), WheelMode.labels(hasAngle = true).toList())
        assertEquals(listOf("Classic", "Smooth", "Quick"), WheelMode.labels(hasAngle = false).toList())

        // Unset pref (DEFAULT = Fine): Fine with angle, Smooth without (Y1 / no angle module)
        assertEquals(WheelMode.FINE, WheelMode.resolve(WheelMode.DEFAULT, hasAngle = true))
        assertEquals(true, WheelMode.isFine(WheelMode.DEFAULT, hasAngle = true))
        assertEquals(WheelMode.FALLBACK, WheelMode.resolve(WheelMode.DEFAULT, hasAngle = false))
        assertEquals(false, WheelMode.isFine(WheelMode.DEFAULT, hasAngle = false))

        // Explicit Classic / Smooth / Quick stay as chosen on both players
        for (stored in 0..2) {
            assertEquals(stored, WheelMode.resolve(stored, hasAngle = true))
            assertEquals(stored, WheelMode.resolve(stored, hasAngle = false))
            assertEquals(false, WheelMode.isFine(stored, hasAngle = true))
            assertEquals(false, WheelMode.isFine(stored, hasAngle = false))
        }

        // Out-of-range stored values fall back to Smooth (never out of bounds on Y1)
        for (bad in listOf(-1, 4, 99)) {
            assertEquals(WheelMode.FALLBACK, WheelMode.resolve(bad, hasAngle = true))
            assertEquals(WheelMode.FALLBACK, WheelMode.resolve(bad, hasAngle = false))
        }
    }
}
