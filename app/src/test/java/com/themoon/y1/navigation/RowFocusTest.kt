package com.themoon.y1.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RowFocusTest {
    private val all = { _: Int -> true }

    private fun next(count: Int, current: Int, delta: Int, loop: Boolean, selectable: (Int) -> Boolean = all) =
        RowFocus.next(count, current, delta, loop, selectable)

    @Test
    fun stepsOneRowInTheWheelDirection() {
        assertEquals(3, next(5, 2, 1, loop = false))
        assertEquals(1, next(5, 2, -1, loop = false))
    }

    @Test
    fun stopsAtTheEndsWhenLoopIsOff() {
        assertNull(next(5, 4, 1, loop = false))
        assertNull(next(5, 0, -1, loop = false))
    }

    @Test
    fun goesRoundAtTheEndsWhenLoopIsOn() {
        assertEquals(0, next(5, 4, 1, loop = true))
        assertEquals(4, next(5, 0, -1, loop = true))
    }

    @Test
    fun skipsRowsThatCannotBeSelected() {
        // Rows 0 and 3 are group headers, row 5 is an info row
        val rows = { i: Int -> i != 0 && i != 3 && i != 5 }
        assertEquals(4, next(6, 2, 1, loop = false, selectable = rows))
        assertEquals(2, next(6, 4, -1, loop = false, selectable = rows))
        assertNull(next(6, 4, 1, loop = false, selectable = rows))
        assertNull(next(6, 1, -1, loop = false, selectable = rows))
        assertEquals(1, next(6, 4, 1, loop = true, selectable = rows))
        assertEquals(4, next(6, 1, -1, loop = true, selectable = rows))
    }

    @Test
    fun selectsTheFirstSelectableRowWhenNoRowIsSelected() {
        val rows = { i: Int -> i >= 2 }
        assertEquals(2, next(5, -1, 1, loop = false, selectable = rows))
        assertEquals(2, next(5, -1, -1, loop = true, selectable = rows))
    }

    @Test
    fun twoFastStepsPastTheLastRowOnTheScreenGoTwoRows() {
        // Row 4 is the last row on the screen and has the focus. Row 5 has no view: the focus stays on row 4
        // until the next layout
        val first = next(10, RowFocus.startRow(focused = 4, last = 3, waiting = -1), 1, loop = false)
        assertEquals(5, first)
        val second = next(10, RowFocus.startRow(focused = 4, last = 5, waiting = 5), 1, loop = false)
        assertEquals(6, second)
        // Up from the first row on the screen
        assertEquals(2, next(10, RowFocus.startRow(focused = 4, last = 3, waiting = 3), -1, loop = false))
    }

    @Test
    fun aStepStartsFromTheFocusedRowWhenNoRowWaitsForItsView() {
        // The focus went to row 7 by another way: the last row of the wheel does not count
        assertEquals(7, RowFocus.startRow(focused = 7, last = 2, waiting = -1))
        // No row has the focus: the last row of the wheel
        assertEquals(2, RowFocus.startRow(focused = -1, last = 2, waiting = -1))
        assertEquals(5, RowFocus.startRow(focused = -1, last = 2, waiting = 5))
        assertEquals(-1, RowFocus.startRow(focused = -1, last = -1, waiting = -1))
    }

    @Test
    fun aNewerSelectionEndsTheWaitOfTheRowBefore() {
        val list = Any()
        val waiting = RowFocus.Waiting()
        assertEquals(-1, waiting.rowOf(list))
        // A step down from row 4 (the last row on the screen) to row 5, which has no view
        waiting.start(list, 5)
        assertEquals(5, waiting.rowOf(list))
        assertEquals(-1, waiting.rowOf(Any()))
        // Two fast steps up before the focus request of row 5 ran: row 4 is on the screen and ends the wait
        assertEquals(4, next(10, RowFocus.startRow(focused = 4, last = 5, waiting = waiting.rowOf(list)), -1, loop = false))
        waiting.end()
        assertEquals(3, next(10, RowFocus.startRow(focused = 4, last = 4, waiting = waiting.rowOf(list)), -1, loop = false))
    }

    @Test
    fun thePostedEndOfAnOlderRowKeepsTheWaitOfANewerRow() {
        val list = Any()
        val waiting = RowFocus.Waiting()
        waiting.start(list, 5)
        waiting.start(list, 6)
        waiting.end(list, 5)
        assertEquals(6, waiting.rowOf(list))
        waiting.end(list, 6)
        assertEquals(-1, waiting.rowOf(list))
    }

    @Test
    fun staysWhenNoOtherRowCanBeSelected() {
        assertNull(next(1, 0, 1, loop = true))
        assertNull(next(3, 1, 1, loop = true) { it == 1 })
        assertNull(next(0, -1, 1, loop = true))
        assertNull(next(3, -1, 1, loop = true) { false })
    }
}
