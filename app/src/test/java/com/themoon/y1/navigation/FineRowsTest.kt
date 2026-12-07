package com.themoon.y1.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FineRowsTest {

    private class Rows(var canFollow: Boolean = true, val last: Int = 100) : FineRows.Target {
        var row = 0
        var held = false
        val log = ArrayList<String>()
        override fun step(direction: Int): FineRows.Step {
            if (row + direction > last) return FineRows.Step.NONE
            row += direction
            held = canFollow
            log.add("row $row")
            return if (canFollow) FineRows.Step.HELD else FineRows.Step.MOVED
        }
        override fun isHeld() = held
        override fun follow(progress: Float) { log.add("at $progress") }
        override fun aligned() { held = false; log.add("click") }
        override fun land() { held = false; log.add("land") }
    }

    @Test
    fun theHighlightFollowsAndClicksWhenAligned() {
        val rows = Rows()
        val fine = FineRows(rows)
        fine.move(1, 4)
        fine.move(3, 4)
        assertEquals(listOf("row 1", "at 0.25", "at 1.0", "click"), rows.log)
    }

    @Test
    fun backToTheRowItLeftIsAlignedThere() {
        val rows = Rows()
        val fine = FineRows(rows)
        fine.move(2, 4)
        fine.move(-2, 4)
        assertEquals(0, rows.row)
        assertEquals(listOf("row 1", "at 0.5", "row 0", "at 1.0", "click"), rows.log)
    }

    @Test
    fun aLiftSnapsToTheNearerRow() {
        val near = Rows()
        FineRows(near).apply { move(1, 4); settle() }
        assertEquals(0, near.row)
        assertEquals("land", near.log.last())
        val far = Rows()
        FineRows(far).apply { move(-3, 4); settle() }
        assertEquals(-1, far.row)
        assertEquals("land", far.log.last())
    }

    @Test
    fun aLongMoveCrossesRows() {
        val rows = Rows()
        FineRows(rows).move(9, 4)
        assertEquals(3, rows.row)
        assertEquals(2, rows.log.count { it == "click" })
    }

    @Test
    fun aScreenThatCannotFollowGoesBackWhenTheThumbGoesBack() {
        val rows = Rows(canFollow = false)
        val fine = FineRows(rows)
        fine.move(2, 4)
        fine.move(-2, 4)
        fine.settle()
        assertEquals(listOf("row 1", "row 0"), rows.log)
    }

    @Test
    fun aListThatChangedUnderTheThumbGetsNoStepBack() {
        val rows = Rows()
        val fine = FineRows(rows)
        fine.move(1, 4)
        rows.held = false
        fine.settle()
        assertEquals(1, rows.row)
    }

    @Test
    fun aStepBackThatCanFollowIsCompleted() {
        val rows = Rows(canFollow = false)
        val fine = FineRows(rows)
        fine.move(1, 4)
        rows.canFollow = true
        fine.move(-1, 4)
        assertEquals(listOf("row 1", "row 0", "at 1.0", "click"), rows.log)
    }

    @Test
    fun aListWithNoRowToSelectIsAnEnd() {
        RowFocus.atEnd = false
        RowFocus.next(0, -1, 1, loop = false) { true }
        assertTrue(RowFocus.atEnd)
    }

    @Test
    fun aTurnBackAtTheListEndMovesAtOnce() {
        val rows = Rows(last = 0)
        val fine = FineRows(rows)
        fine.move(3, 4)
        assertEquals(emptyList<String>(), rows.log)
        fine.move(-1, 4)
        assertEquals(listOf("row -1", "at 0.25"), rows.log)
    }
}
