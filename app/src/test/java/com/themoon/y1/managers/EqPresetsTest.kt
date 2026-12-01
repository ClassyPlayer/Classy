package com.themoon.y1.managers

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqPresetsTest {
    @Test
    fun offAndUnknownPresetsAreFlat() {
        assertArrayEquals(IntArray(10), EqPresets.levels(0))
        assertArrayEquals(IntArray(10), EqPresets.levels(99))
        assertArrayEquals(IntArray(10), EqPresets.levels(-1))
    }

    @Test
    fun eachNamedPresetHasACurveThatIsNotFlat() {
        for (i in 1 until EqPresets.NAMES.size) {
            val levels = EqPresets.levels(i)
            assertEquals(EqPresets.BAND_HZ.size, levels.size)
            assertTrue(EqPresets.NAMES[i], levels.any { it != 0 })
            assertTrue(EqPresets.NAMES[i], levels.all { it in -AudioEffectPlan.MAX_BAND_LEVEL..AudioEffectPlan.MAX_BAND_LEVEL })
        }
    }

    @Test
    fun bassBoosterRaisesTheLowBandsOnly() {
        val levels = EqPresets.levels(EqPresets.NAMES.indexOf("Bass Booster"))
        assertTrue(levels[0] > 0)
        assertEquals(0, levels[9])
    }

    @Test
    fun levelAtABandIsThatBand() {
        val levels = EqPresets.levels(1)
        for (i in EqPresets.BAND_HZ.indices) assertEquals(levels[i], EqPresets.levelAt(levels, EqPresets.BAND_HZ[i]))
    }

    @Test
    fun levelAtIsAStraightLineOnALogAxis() {
        val levels = IntArray(10).also { it[0] = 0; it[1] = 600 }
        // 44 Hz is about half way from 31 to 62 Hz on a log axis
        assertEquals(300, EqPresets.levelAt(levels, 44), 10)
    }

    @Test
    fun levelOutsideTheBandsIsTheNearestBand() {
        val levels = IntArray(10) { it * 100 }
        assertEquals(0, EqPresets.levelAt(levels, 20))
        assertEquals(900, EqPresets.levelAt(levels, 20000))
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) = assertTrue("$actual", kotlin.math.abs(expected - actual) <= delta)
}
