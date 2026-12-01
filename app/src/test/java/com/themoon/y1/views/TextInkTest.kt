package com.themoon.y1.views

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextInkTest {
    private fun bitmap(rows: List<String>, rowBytes: Int): ByteArray {
        val b = ByteArray(rowBytes * rows.size)
        rows.forEachIndexed { y, r -> r.forEachIndexed { x, c -> if (c != '.') b[y * rowBytes + x] = 0x40 } }
        return b
    }

    @Test
    fun findsTheFirstAndTheEndColumnOfAllRows() {
        val px = bitmap(listOf("..#.....", "....##..", ".#......"), rowBytes = 8)
        assertArrayEquals(intArrayOf(1, 6), TextInk.columns(px, rowBytes = 8, w = 8, h = 3))
    }

    @Test
    fun readsOnlyTheAreaNotTheRowPadding() {
        // Rows of 8 bytes, area 5 wide: the ink in columns 6 and 7 is padding
        val px = bitmap(listOf(".#....##", "..#....."), rowBytes = 8)
        assertArrayEquals(intArrayOf(1, 3), TextInk.columns(px, rowBytes = 8, w = 5, h = 2))
    }

    @Test
    fun noInkGivesNull() {
        assertNull(TextInk.columns(ByteArray(16), rowBytes = 4, w = 4, h = 4))
    }

    @Test
    fun oneColumn() {
        val px = bitmap(listOf("...", "..#"), rowBytes = 3)
        assertArrayEquals(intArrayOf(2, 3), TextInk.columns(px, rowBytes = 3, w = 3, h = 2))
    }
}
