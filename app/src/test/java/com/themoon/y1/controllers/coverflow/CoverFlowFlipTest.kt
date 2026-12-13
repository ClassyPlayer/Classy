package com.themoon.y1.controllers.coverflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.themoon.y1.views.ClassyMetrics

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

    @Test
    fun moveIsSlowAtTheStartAndAtTheEnd() {
        assertEquals(0f, CoverFlowFlip.move(0f), 0f)
        assertEquals(0.5f, CoverFlowFlip.move(0.5f), 1e-6f)
        assertEquals(1f, CoverFlowFlip.move(1f), 0f)
        assertTrue(CoverFlowFlip.move(0.1f) < 0.1f)
        assertTrue(CoverFlowFlip.move(0.9f) > 0.9f)
        assertEquals(1f, CoverFlowFlip.move(3f), 0f)
    }

    @Test
    fun panelTurnsBackInTheFirstPartOfTheMove() {
        assertEquals(1f, CoverFlowFlip.turnBack(0f), 0f)
        assertEquals(0f, CoverFlowFlip.turnBack(CoverFlowFlip.TURN_BACK_PART), 0f)
        assertEquals(0f, CoverFlowFlip.turnBack(1f), 0f)
        // The tilt starts when the cover is flat
        assertEquals(0f, CoverFlowFlip.tilt(0.3f), 0f)
        assertEquals(0f, CoverFlowFlip.tilt(CoverFlowFlip.TURN_BACK_PART), 0f)
        assertEquals(1f, CoverFlowFlip.tilt(1f), 0f)
    }

    @Test
    fun tiltedCoverIsAsWideAsTheNowPlayingArt() {
        val side = ClassyMetrics.ART_SIZE.toFloat()
        val tilt = ClassyMetrics.artTilt(side)
        val shown = CoverFlowFlip.projectedWidth(side * tilt.scaleX, tilt.rotationY, tilt.cameraDistancePx)
        assertEquals(side * ClassyMetrics.TILT_WIDTH_RATIO, shown, 0.01f)
        // The same as the projection of the Now Playing art
        assertEquals(ClassyMetrics.projectTilted(tilt, side).first, shown, 0.01f)
    }

    @Test
    fun sideCoversFadeOutInTheFirstPartOfTheMove() {
        assertEquals(1f, CoverFlowFlip.sideLevel(0f), 0f)
        assertEquals(0.5f, CoverFlowFlip.sideLevel(CoverFlowFlip.SIDES_GONE_PART / 2f), 1e-6f)
        assertEquals(0f, CoverFlowFlip.sideLevel(CoverFlowFlip.SIDES_GONE_PART), 0f)
        assertEquals(0f, CoverFlowFlip.sideLevel(1f), 0f)
    }

    @Test
    fun flatCoverKeepsItsWidth() {
        assertEquals(204f, CoverFlowFlip.projectedWidth(204f, 0f, 500f), 1e-4f)
        // Turned to the user, the right edge is nearer and the width on the screen is larger than the cosine
        assertTrue(CoverFlowFlip.projectedWidth(204f, -30f, 500f) > 204f * 0.866f)
    }
}
