package com.themoon.y1.views

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollThumbTest {
    @Test
    fun aListThatFitsHasNoThumb() {
        assertEquals(0, ScrollThumb.length(range = 300, extent = 300, track = 324, minLength = 24))
        assertEquals(0, ScrollThumb.length(range = 200, extent = 330, track = 324, minLength = 24))
        assertEquals(0, ScrollThumb.length(range = 0, extent = 0, track = 324, minLength = 24))
    }

    @Test
    fun theThumbIsThePartOfTheListInView() {
        // 8.7 of 20 rows in view
        assertEquals(140, ScrollThumb.length(range = 2000, extent = 868, track = 324, minLength = 24))
        // Half of the list in view
        assertEquals(162, ScrollThumb.length(range = 660, extent = 330, track = 324, minLength = 24))
    }

    @Test
    fun theThumbOfALongListKeepsALeastLength() {
        assertEquals(24, ScrollThumb.length(range = 584_00, extent = 868, track = 324, minLength = 24))
        // A way shorter than the least length: the thumb is the full way
        assertEquals(10, ScrollThumb.length(range = 1000, extent = 100, track = 10, minLength = 24))
    }

    @Test
    fun theThumbGoesFromTheTopToTheBottomOfItsWay() {
        val length = ScrollThumb.length(range = 2000, extent = 868, track = 324, minLength = 24)
        assertEquals(0, ScrollThumb.top(2000, 868, offset = 0, track = 324, length = length))
        assertEquals(324 - length, ScrollThumb.top(2000, 868, offset = 2000 - 868, track = 324, length = length))
        assertEquals((324 - length) / 2, ScrollThumb.top(2000, 868, offset = (2000 - 868) / 2, track = 324, length = length))
    }

    @Test
    fun anOffsetPastAnEndStaysAtThatEnd() {
        assertEquals(0, ScrollThumb.top(2000, 868, offset = -50, track = 324, length = 140))
        assertEquals(184, ScrollThumb.top(2000, 868, offset = 5000, track = 324, length = 140))
    }
}
