package com.themoon.y1.controllers.coverflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverFlowPanelRowsTest {

    private fun rows(count: Int, visible: Int = 7) = CoverFlowPanelRows(visible).apply { reset(count) }

    @Test
    fun highlightMovesInTheRowsInView() {
        val r = rows(12)
        repeat(6) { assertTrue(r.step(1, loop = false)) }
        assertEquals(6, r.selected)
        assertEquals(0, r.first)
    }

    @Test
    fun tracksMoveOneRowFromTheBottomAndTheTopRow() {
        val r = rows(12)
        repeat(7) { r.step(1, loop = false) }
        assertEquals(7, r.selected)
        assertEquals(1, r.first)
        repeat(3) { r.step(-1, loop = false) }
        assertEquals(4, r.selected)
        assertEquals(1, r.first)
        repeat(4) { r.step(-1, loop = false) }
        assertEquals(0, r.selected)
        assertEquals(0, r.first)
    }

    @Test
    fun staysAtTheEndsWithoutLoop() {
        val r = rows(3)
        assertFalse(r.step(-1, loop = false))
        assertEquals(0, r.selected)
        repeat(2) { assertTrue(r.step(1, loop = false)) }
        assertFalse(r.step(1, loop = false))
        assertEquals(2, r.selected)
    }

    @Test
    fun goesRoundTheEndsWithLoop() {
        val r = rows(12)
        assertTrue(r.step(-1, loop = true))
        assertEquals(11, r.selected)
        assertEquals(5, r.first)
        assertTrue(r.step(1, loop = true))
        assertEquals(0, r.selected)
        assertEquals(0, r.first)
    }

    @Test
    fun oneTrackOrNoTrackDoesNotMove() {
        assertFalse(rows(1).step(1, loop = true))
        val empty = rows(0)
        assertFalse(empty.step(1, loop = true))
        assertEquals(0, empty.selected)
        assertEquals(-1, empty.trackAt(0))
    }

    @Test
    fun rowsBelowTheLastTrackShowNoTrack() {
        val r = rows(3)
        assertEquals(2, r.trackAt(2))
        assertEquals(-1, r.trackAt(3))
        assertEquals(-1, r.trackAt(7))
        assertEquals(-1, r.trackAt(-1))
    }

    @Test
    fun resetPutsTheSelectedTrackInView() {
        val r = CoverFlowPanelRows(7)
        r.reset(20, selected = 15)
        assertEquals(15, r.selected)
        assertEquals(9, r.first)
        r.reset(4, selected = 9)
        assertEquals(3, r.selected)
        assertEquals(0, r.first)
    }
}
