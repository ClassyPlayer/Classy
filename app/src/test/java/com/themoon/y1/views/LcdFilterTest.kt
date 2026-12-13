package com.themoon.y1.views

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LcdFilterTest {
    /** One row of subpixel coverage; the result as (R, G, B, A) of each pixel, cover then inverse. */
    private fun packRow(sub: IntArray): Pair<List<IntArray>, List<IntArray>> {
        val a8 = ByteArray(sub.size) { sub[it].toByte() }
        val w = sub.size / 3
        val cover = ByteArray(4 * w)
        val inverse = ByteArray(4 * w)
        LcdFilter.pack(a8, sub.size, sub.size, 1, 0, w, cover, inverse)
        fun px(b: ByteArray) = (0 until w).map { x -> IntArray(4) { b[4 * x + it].toInt() and 0xFF } }
        return px(cover) to px(inverse)
    }

    @Test
    fun fullInkIsFullCoverInEveryStripe() {
        val (cover, inverse) = packRow(IntArray(9) { 255 })
        // The middle pixel has ink on both sides: all of the filter
        assertArrayEquals(intArrayOf(255, 255, 255, 255), cover[1])
        assertArrayEquals(intArrayOf(0, 0, 0, 255), inverse[1])
    }

    @Test
    fun noInkIsTransparentAndInverseIsWhite() {
        val (cover, inverse) = packRow(IntArray(6))
        assertArrayEquals(intArrayOf(0, 0, 0, 0), cover[0])
        assertArrayEquals(intArrayOf(255, 255, 255, 255), inverse[0])
    }

    @Test
    fun inkOnTheRedStripeGivesMostToRed() {
        // Ink only on the first stripe of pixel 1
        val sub = IntArray(9).also { it[3] = 255 }
        val (cover, _) = packRow(sub)
        assertArrayEquals(intArrayOf(86, 77, 8, 86), cover[1]) // 86, 77, 8 / 256 of 255; alpha = the largest
        // The blue stripe of pixel 0 is next to it
        assertEquals(77, cover[0][2])
    }

    @Test
    fun pixelColumnsReachTheFilterSpread() {
        // Ink in subpixels 6..8 (pixel 2): the filter reaches subpixels 4..10, pixels 1..3
        assertArrayEquals(intArrayOf(1, 4), LcdFilter.pixelColumns(6, 9, 10))
        assertArrayEquals(intArrayOf(0, 2), LcdFilter.pixelColumns(0, 3, 2))
    }
}
