package com.themoon.y1.managers

import org.junit.Assert.assertEquals
import org.junit.Test

class ShuffleModeTest {

    @Test
    fun theModeComesFromTheTwoValues() {
        assertEquals(ShuffleMode.OFF, ShuffleMode.of(on = false, byAlbum = false))
        assertEquals(ShuffleMode.OFF, ShuffleMode.of(on = false, byAlbum = true))
        assertEquals(ShuffleMode.SONGS, ShuffleMode.of(on = true, byAlbum = false))
        assertEquals(ShuffleMode.ALBUMS, ShuffleMode.of(on = true, byAlbum = true))
    }

    @Test
    fun eachModeHasItsText() {
        assertEquals(listOf("Off", "Songs", "Albums"), ShuffleMode.LABELS.toList())
        assertEquals("Albums", ShuffleMode.LABELS[ShuffleMode.ALBUMS])
    }
}
