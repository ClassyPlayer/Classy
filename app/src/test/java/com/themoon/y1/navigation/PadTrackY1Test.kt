package com.themoon.y1.navigation

import com.themoon.y1.games.WheelPads
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The pad decoding with the 8 pads of the Y1 (16 positions a turn). */
class PadTrackY1Test {
    private fun pads(vararg p: Int) = p.fold(0) { m, i -> m or (1 shl i) }

    @Before
    fun useY1() = WheelPads.use(WheelPads.Y1)

    @After
    fun backToY2() = WheelPads.use(WheelPads.Y2)

    @Test
    fun sixteenPositions() {
        assertEquals(8, WheelPads.PADS)
        assertEquals(0xff, WheelPads.MASK)
        assertEquals(16, PadDecoder.POSITIONS)
    }

    @Test
    fun knownPositions() {
        val r = PadDecoder.Reader()
        // 12 o'clock is between pads 1 and 2; half a pad = one position
        assertEquals(0, r.read(pads(1, 2), PadDecoder.NONE))
        assertEquals(1, r.read(pads(2), PadDecoder.NONE))
        assertEquals(15, r.read(pads(1), PadDecoder.NONE))
        assertEquals(4, r.read(pads(3, 4), PadDecoder.NONE))
        // Pad 8 is next to pad 1 (bits 7 and 0)
        assertEquals(12, r.read(pads(7, 0), PadDecoder.NONE))
        assertEquals(PadDecoder.NONE, r.read(0, PadDecoder.NONE))
    }

    @Test
    fun aClockwiseTurnOfTheY1GoesOnePositionAtATime() {
        // The masks of one slow clockwise turn, read from a Y1 (each change, in order)
        val turn = intArrayOf(2, 6, 14, 12, 8, 24, 16, 48, 32, 96, 64, 192, 128, 129, 1, 3, 2, 6)
        val r = PadDecoder.Reader()
        var last = r.read(turn[0], PadDecoder.NONE)
        for (mask in turn.drop(1)) {
            val p = r.read(mask, last)
            assertEquals("mask $mask", 1, PadDecoder.shortest(last, p))
            last = p
        }
    }

    @Test
    fun everyRealTouchHasAPosition() {
        // A thumb covers 1–3 of the larger Y1 pads
        val r = PadDecoder.Reader()
        for (mask in 1 until (1 shl 8)) {
            if (Integer.bitCount(mask) > 3) continue
            val p = r.read(mask, PadDecoder.NONE)
            assertTrue("mask $mask -> $p", p in 0 until PadDecoder.POSITIONS)
        }
    }

    @Test
    fun shortestWayWrapsAtSixteen() {
        assertEquals(2, PadDecoder.shortest(15, 1))
        assertEquals(-2, PadDecoder.shortest(1, 15))
        assertEquals(8, PadDecoder.shortest(0, 8))
    }

    @Test
    fun ratesDivideTheSixteenPositions() {
        val g = WheelPads.Y1
        for (mode in 1 until g.perTurn.size) assertEquals("mode $mode", 0, PadDecoder.POSITIONS % g.perTurn[mode])
        assertEquals(0, PadDecoder.POSITIONS % g.valuePositions)
    }

    @Test
    fun turnsOfTheY1Pads() {
        assertEquals(0.0, WheelPads.turns(pads(1, 2))!!, 1e-9)
        assertEquals(0.25, WheelPads.turns(pads(3, 4))!!, 1e-9)
        assertEquals(0.5, WheelPads.turns(pads(5, 6))!!, 1e-9)
        assertEquals(0.75, WheelPads.turns(pads(7, 0))!!, 1e-9)
    }
}
