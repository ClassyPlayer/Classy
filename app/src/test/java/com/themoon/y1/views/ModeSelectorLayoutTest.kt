package com.themoon.y1.views

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeSelectorLayoutTest {

    // Off, Songs, Albums at the iPod sizes (x 1.5)
    private val texts = floatArrayOf(27f, 60f, 70f)

    @Test
    fun thePartsFillTheBoxWithTheSameSpaceAtEachSideOfEachText() {
        val parts = ModeSelectorLayout.partWidths(texts, 300f)

        assertEquals(300f, parts.sum(), 0.01f)
        // (300 - 157) / 6 at each side
        assertArrayEquals(floatArrayOf(74.67f, 107.67f, 117.67f), parts, 0.01f)
    }

    @Test
    fun theBoxKeepsItsWidthWhenTheTextsFit() {
        assertEquals(300f, ModeSelectorLayout.boxWidth(texts, 300f, 348f, 8f), 0f)
        assertEquals(1f, ModeSelectorLayout.textScale(texts, 300f, 8f), 0f)
    }

    @Test
    fun theBoxGrowsForLongerTextsUpToItsLimit() {
        val longer = floatArrayOf(115f, 95f, 85f)

        assertEquals(343f, ModeSelectorLayout.boxWidth(longer, 300f, 348f, 8f), 0.01f)
        assertEquals(348f, ModeSelectorLayout.boxWidth(floatArrayOf(150f, 120f, 110f), 300f, 348f, 8f), 0f)
    }

    @Test
    fun theTextGetsSmallerWhenTheWidestBoxIsTooNarrow() {
        val scale = ModeSelectorLayout.textScale(floatArrayOf(150f, 120f, 110f), 348f, 8f)

        // 380 px of text in 348 - 48 = 300 px
        assertEquals(300f / 380f, scale, 0.001f)
    }
}
