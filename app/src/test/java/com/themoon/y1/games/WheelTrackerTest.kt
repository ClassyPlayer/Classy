package com.themoon.y1.games

import com.themoon.y1.navigation.PadDecoder
import com.themoon.y1.navigation.PadFollower
import com.themoon.y1.navigation.PadSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelTrackerTest {
    private val tracker = WheelTracker(PadSource.follower(useAngle = false))
    private val reader = PadDecoder.Reader()

    /** A mask as the mask source reads it ([PadSource] without the angle). */
    private fun WheelTracker.onMask(mask: Int, timeMs: Long) = onPosition(reader.read(mask, near), timeMs)

    /** The pads [from] to [to] (clockwise, inclusive) as a mask. */
    private fun pads(from: Int, to: Int = from): Int {
        var mask = 0
        var pad = from
        while (true) {
            mask = mask or (1 shl pad)
            if (pad == to) return mask
            pad = (pad + 1) % WheelPads.PADS
        }
    }

    private fun turnOf(inputs: List<GameInput>) = inputs.filterIsInstance<GameInput.Wheel>().sumOf { it.delta.toDouble() }
    private fun angleOf(inputs: List<GameInput>) = inputs.filterIsInstance<GameInput.WheelTouch>().lastOrNull()?.angle

    @Test
    fun padsAreClockwiseFromTheTop() {
        // The even grid of the Y2: Menu at pad 3.75, Next 7.5, Play/Pause 11.25, Previous 15 (0)
        assertEquals(0.0, WheelPads.padTurns(3.75), 1e-9)
        assertEquals(0.25, WheelPads.turns(pads(7, 8))!!, 1e-9)
        assertEquals(0.5, WheelPads.padTurns(11.25), 1e-9)
        // Across the seam between pad 14 and pad 0
        assertEquals(0.75, WheelPads.turns(pads(14, 1))!!, 1e-9)
        assertNull(WheelPads.turns(0))
    }

    @Test
    fun guestAngleIsTheCounterClockwiseRingFromTheRight() {
        assertEquals(64, WheelPads.guestAngle(0.0))
        assertEquals(0, WheelPads.guestAngle(0.25))
        assertEquals(192, WheelPads.guestAngle(0.5))
        assertEquals(128, WheelPads.guestAngle(0.75))
    }

    @Test
    fun aTouchReportsWhereTheFingerRestsWithoutTurning() {
        val inputs = tracker.onMask(pads(3, 4), 0)
        assertEquals(0.0, turnOf(inputs), 0.0)
        assertEquals(64, angleOf(inputs))
    }

    @Test
    fun aFullClockwiseTurnIsNinetySixDetents() {
        var time = 0L
        var turn = 0.0
        // Pad, pad pair, pad... twice round: 60 half-pad steps
        for (step in 0..60) {
            val pad = (4 + step / 2) % WheelPads.PADS
            val mask = if (step % 2 == 0) pads(pad) else pads(pad, (pad + 1) % WheelPads.PADS)
            turn += turnOf(tracker.onMask(mask, time))
            time += 10
        }
        // 2 turns = 192 detents = 96 of delta, less the dead band at the start (one position) and the part of a detent
        // still kept
        val deadBand = WheelTracker.DETENTS_PER_TURN / 2.0 / PadDecoder.POSITIONS
        assertEquals(96.0 - deadBand, turn, 0.5)
    }

    @Test
    fun counterClockwiseIsNegative() {
        var time = 0L
        var turn = 0.0
        // Pad 8 to pad 5, half a pad at a time
        for (step in 0..6) {
            val pad = 8 - (step + 1) / 2
            turn += turnOf(tracker.onMask(if (step % 2 == 0) pads(pad) else pads(pad, pad + 1), time))
            time += 10
        }
        // 3 pads = 0.2 turn = 19 detents, less the dead band
        assertTrue(turn < -7)
    }

    @Test
    fun aFingerBetweenTwoPadsDoesNotScroll() {
        tracker.onMask(pads(6), 0)
        var time = 10L
        repeat(20) {
            val inputs = tracker.onMask(if (it % 2 == 0) pads(6, 7) else pads(6), time)
            assertEquals(0.0, turnOf(inputs), 0.0)
            time += 10
        }
    }

    @Test
    fun aMomentWithoutPadsIsNotALift() {
        tracker.onMask(pads(13), 0)
        assertTrue(tracker.onMask(0, 20).isEmpty())
        // The finger slid on: the turn goes on from pad 13
        assertTrue(turnOf(tracker.onMask(pads(14), 40)) > 0)
    }

    @Test
    fun aFarTouchAfterAMomentWithoutPadsIsAnotherFinger() {
        tracker.onMask(pads(13), 0)
        tracker.onMask(0, 20)
        // 3 pads away after a read with no pad: the touch rests there, with no turn
        val inputs = tracker.onMask(pads(1), 40)
        assertEquals(0.0, turnOf(inputs), 0.0)
        val there = PadDecoder.Reader().read(pads(1), PadDecoder.NONE)
        assertEquals(WheelPads.guestAngle(there.toDouble() / PadDecoder.POSITIONS), angleOf(inputs))
    }

    @Test
    fun aSecondFingerDoesNotMoveTheTouch() {
        tracker.onMask(pads(4), 0)
        // A second finger far away: the group near the first one stays the touch
        val inputs = tracker.onMask(pads(4) or pads(11), 10)
        assertEquals(0.0, turnOf(inputs), 0.0)
        assertTrue(inputs.none { it is GameInput.WheelTouch })
    }

    @Test
    fun aLiftIsReportedOnce() {
        tracker.onMask(pads(2), 0)
        assertTrue(tracker.onMask(0, 30).isEmpty())
        assertEquals(listOf(GameInput.WheelTouch(null)), tracker.onMask(0, PadFollower.LIFT_MS))
        assertTrue(tracker.onMask(0, 200).isEmpty())
        // The next touch starts afresh: no turn from the old position
        val inputs = tracker.onMask(pads(10), 300)
        assertEquals(0.0, turnOf(inputs), 0.0)
    }

    @Test
    fun liftWithoutATouchIsNothing() {
        assertTrue(tracker.lift().isEmpty())
    }
}
