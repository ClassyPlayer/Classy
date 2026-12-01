package com.themoon.y1.models

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.io.File

class AlbumIndexCacheTest {
    @Before
    @After
    fun clear() {
        AlbumIndexCache.clear()
    }

    private val one = listOf(SongItem(File("/Music/A/1.mp3"), "1", "X", "A"))
    private val two = one + SongItem(File("/Music/B/1.mp3"), "1", "Y", "B")

    @Test
    fun theSameVersionIsMadeOnlyOnce() {
        var made = 0
        val first = AlbumIndexCache.get(1, false) { made++; one }
        val again = AlbumIndexCache.get(1, false) { made++; one }
        assertSame(first, again)
        assertEquals(1, made)
    }

    @Test
    fun aNewVersionOrGroupAlbumsMakesItAgain() {
        AlbumIndexCache.get(1, false) { one }
        assertEquals(2, AlbumIndexCache.get(2, false) { two }.firstSongs.size)
        assertEquals(true, AlbumIndexCache.get(2, true) { two }.byArtist)
    }

    @Test
    fun anOlderIndexDoesNotReplaceANewerOne() {
        val newer = AlbumIndex.of(two, false)
        AlbumIndexCache.put(5, newer)
        AlbumIndexCache.put(4, AlbumIndex.of(one, false))
        assertSame(newer, AlbumIndexCache.get(5, false) { error("no build") })
    }

    @Test
    fun getWaitsForTheBackgroundBuild_anddoesNotBuildAgain() {
        AlbumIndexCache.prepare(7, two, false)
        val index = AlbumIndexCache.get(7, false) { error("built twice") }
        assertEquals(2, index.firstSongs.size)
    }
}
