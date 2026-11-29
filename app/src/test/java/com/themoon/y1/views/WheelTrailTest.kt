package com.themoon.y1.views

import org.junit.Assert.assertEquals
import org.junit.Test

class WheelTrailTest {

    @Test
    fun keepsTheLastPointsOldestFirst() {
        val trail = WheelTrail(3, 100)
        for (i in 1..5) trail.add(i / 10.0, i.toLong())
        assertEquals(3, trail.size)
        assertEquals(0.3, trail.turn(0), 1e-9)
        assertEquals(0.4, trail.turn(1), 1e-9)
        assertEquals(0.5, trail.turn(2), 1e-9)
    }

    @Test
    fun pointsFadeOut() {
        val trail = WheelTrail(4, 100)
        trail.add(0.25, 1000)
        assertEquals(1f, trail.strength(0, 1000), 1e-6f)
        assertEquals(0.5f, trail.strength(0, 1050), 1e-6f)
        assertEquals(0f, trail.strength(0, 1100), 1e-6f)
        // A clock that goes back (a point from the future) shows nothing
        assertEquals(0f, trail.strength(0, 900), 1e-6f)
    }

    @Test
    fun clearRemovesAllPoints() {
        val trail = WheelTrail(2, 100)
        trail.add(0.1, 0)
        trail.add(0.2, 0)
        trail.clear()
        assertEquals(0, trail.size)
        trail.add(0.7, 0)
        assertEquals(1, trail.size)
        assertEquals(0.7, trail.turn(0), 1e-9)
    }
}
