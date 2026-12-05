package com.themoon.y1.views

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListGlideNearTest {
    @Test
    fun rowsOnTheListAndJustPastItAreNear() {
        assertTrue(ListGlide.isNear(0, 40, 320))
        assertTrue(ListGlide.isNear(-80, 40, 320))
        assertTrue(ListGlide.isNear(360, 40, 320))
    }

    @Test
    fun rowsFarPastTheListAreNot() {
        assertFalse(ListGlide.isNear(-120, 40, 320))
        assertFalse(ListGlide.isNear(400, 40, 320))
    }
}
