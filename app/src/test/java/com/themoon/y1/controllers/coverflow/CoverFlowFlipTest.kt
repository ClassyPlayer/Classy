package com.themoon.y1.controllers.coverflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverFlowFlipTest {

    @Test
    fun sevenRowsFillThePanelOfTheY2() {
        // 360 px screen, 30 px status bar
        assertEquals(318, CoverFlowFlip.panelHeight(330))
        assertEquals(7, CoverFlowFlip.rows(330))
        assertEquals(318, CoverFlowFlip.HEADER_HEIGHT + 7 * CoverFlowFlip.ROW_HEIGHT)
    }

    @Test
    fun aSmallAreaStillHasOneRow() {
        assertEquals(1, CoverFlowFlip.rows(40))
    }

    @Test
    fun turnStartsFastAndEndsSlow() {
        assertEquals(0f, CoverFlowFlip.progress(0f, 1f, 0f), 0f)
        assertEquals(1f, CoverFlowFlip.progress(0f, 1f, 1f), 0f)
        assertEquals(0.75f, CoverFlowFlip.progress(0f, 1f, 0.5f), 1e-6f)
        // On its edge after about 2 of 8 frames
        assertTrue(CoverFlowFlip.progress(0f, 1f, 0.3f) > CoverFlowFlip.EDGE)
        assertTrue(CoverFlowFlip.progress(0f, 1f, 0.25f) < CoverFlowFlip.EDGE)
    }

    @Test
    fun turnGoesBackFromWhereItIs() {
        assertEquals(0.6f, CoverFlowFlip.progress(0.6f, 0f, 0f), 0f)
        assertEquals(0f, CoverFlowFlip.progress(0.6f, 0f, 1f), 0f)
        assertEquals(162L, CoverFlowFlip.durationMs(-0.6f))
        assertEquals(270L, CoverFlowFlip.durationMs(1f))
        assertEquals(1L, CoverFlowFlip.durationMs(0f))
    }

    @Test
    fun timeOutsideTheTurnIsItsEnd() {
        assertEquals(0f, CoverFlowFlip.progress(0f, 1f, -1f), 0f)
        assertEquals(1f, CoverFlowFlip.progress(0f, 1f, 2f), 0f)
    }

    @Test
    fun coverAndPanelAreOneTurn() {
        assertEquals(0f, CoverFlowFlip.coverAngle(0f), 0f)
        assertEquals(0f, CoverFlowFlip.panelAngle(1f), 0f)
        // On the edge, the two sides are in one plane
        assertEquals(-90f, CoverFlowFlip.coverAngle(CoverFlowFlip.EDGE), 0f)
        assertEquals(90f, CoverFlowFlip.panelAngle(CoverFlowFlip.EDGE), 0f)
        // The back is the front turned by a half turn
        assertEquals(180f, CoverFlowFlip.panelAngle(0.7f) - CoverFlowFlip.coverAngle(0.7f), 1e-4f)
        assertFalse(CoverFlowFlip.showsPanel(0.49f))
        assertTrue(CoverFlowFlip.showsPanel(0.5f))
    }

    @Test
    fun albumTextIsGoneBeforeThePanelShows() {
        assertEquals(1f, CoverFlowFlip.textLevel(0f), 0f)
        assertEquals(0.5f, CoverFlowFlip.textLevel(0.125f), 1e-6f)
        assertEquals(0f, CoverFlowFlip.textLevel(CoverFlowFlip.TEXT_GONE), 0f)
        assertEquals(0f, CoverFlowFlip.textLevel(1f), 0f)
        assertTrue(CoverFlowFlip.TEXT_GONE < CoverFlowFlip.EDGE)
    }
}
