package com.themoon.y1.controllers.coverflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wheel Mode Fine: the covers follow the thumb between two albums ([CoverFlowMotion.fineStep]). */
class CoverFlowMotionFineTest {

    private val frameMs = 16L

    private fun run(m: CoverFlowMotion, startMs: Long, endMs: Long): Long {
        var t = startMs
        while (t < endMs) {
            t += frameMs
            if (!m.frame(t)) break
        }
        return t
    }

    @Test
    fun aFineStepMovesTheTargetButTheCoversWait() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        assertEquals(11, m.target)
        assertTrue(m.isHeld)
        assertFalse("nothing to move before the thumb does", m.isMoving)
        assertEquals(10f, m.pos, 0f)
    }

    @Test
    fun theCoversFollowTheThumbAndRestWithIt() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        m.follow(0.4f)
        assertTrue(m.isMoving)
        run(m, 0L, 1000L)
        assertEquals(10.4f, m.pos, 1e-4f)
        assertFalse("the thumb rests: no frames", m.isMoving)
        assertEquals(11, m.target)
    }

    @Test
    fun theFollowNeverPassesTheThumb() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        m.follow(0.5f)
        var t = 0L
        while (t < 500L) {
            t += frameMs
            m.frame(t)
            assertTrue("never past the thumb", m.pos <= 10.5f + 1e-4f)
        }
    }

    @Test
    fun releaseLandsOnTheTarget() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        m.follow(0.7f)
        val t = run(m, 0L, 1000L)
        m.release()
        assertFalse(m.isHeld)
        run(m, t, t + 1000L)
        assertEquals(11f, m.pos, 0f)
        assertFalse(m.isMoving)
    }

    @Test
    fun aStepBackFromTheThumbKeepsTheCoversWhereTheyAre() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        m.follow(0.3f)
        val t = run(m, 0L, 1000L)
        // The thumb went back to the album it left: the target goes back, the covers follow from 10.3
        m.fineStep(-1)
        assertEquals(10, m.target)
        assertTrue(m.isHeld)
        m.frame(t + frameMs)
        assertEquals(10.3f, m.pos, 1e-3f)
        m.follow(1f)
        m.release()
        run(m, t + frameMs, t + 2000L)
        assertEquals(10f, m.pos, 0f)
    }

    @Test
    fun theNextAlbumStartsWhereTheLastOneEnded() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        m.follow(1f)
        m.release()
        m.fineStep(1)
        assertEquals(12, m.target)
        m.follow(0.5f)
        run(m, 0L, 1000L)
        assertEquals(11.5f, m.pos, 1e-4f)
    }

    @Test
    fun aWholeStepOrAFlyByEndsTheHold() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        m.step(1, 0L)
        assertFalse(m.isHeld)
        assertEquals(12, m.target)
        m.fineStep(1)
        m.flyTo(40)
        assertFalse(m.isHeld)
        assertTrue(m.flying)
    }

    @Test
    fun aFineStepDuringAFlyByStopsItWhereItIs() {
        val m = CoverFlowMotion()
        m.reset(0)
        m.flyTo(30)
        var t = 0L
        repeat(10) { t += frameMs; m.frame(t) }
        val at = m.pos
        m.fineStep(1)
        assertFalse(m.flying)
        assertEquals("one album from the covers", Math.round(at) + 1, m.target)
        m.frame(t + frameMs)
        assertEquals("the covers wait at the thumb", at, m.pos, 0.05f)
    }

    @Test
    fun shiftMovesTheHold() {
        val m = CoverFlowMotion()
        m.reset(10)
        m.fineStep(1)
        m.follow(0.5f)
        run(m, 0L, 1000L)
        m.shift(-10)
        assertEquals(1, m.target)
        assertEquals(0.5f, m.pos, 1e-4f)
        assertFalse("still at the thumb", m.isMoving)
        m.follow(1f)
        run(m, 1000L, 2000L)
        assertEquals(1f, m.pos, 1e-4f)
    }
}
