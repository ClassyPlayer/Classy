package com.themoon.y1.models

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.io.File

class LibraryIndexCacheTest {
    @Before
    @After
    fun clear() {
        LibraryIndexCache.clear()
    }

    private val one = listOf(SongItem(File("/Music/A/1.mp3"), "1", "X", "A"))
    private val two = one + SongItem(File("/Music/B/1.mp3"), "1", "Y", "B")

    @Test
    fun theSameVersionIsMadeOnlyOnce() {
        var made = 0
        val first = LibraryIndexCache.get(1, false) { made++; one }
        val again = LibraryIndexCache.get(1, false) { made++; one }
        assertSame(first, again)
        assertEquals(1, made)
    }

    @Test
    fun aNewVersionOrGroupAlbumsMakesItAgain() {
        LibraryIndexCache.get(1, false) { one }
        assertEquals(2, LibraryIndexCache.get(2, false) { two }.albums.firstSongs.size)
        assertEquals(true, LibraryIndexCache.get(2, true) { two }.albums.byArtist)
    }

    @Test
    fun anOlderIndexDoesNotReplaceANewerOne() {
        val newer = LibraryIndex.of(two, false)
        LibraryIndexCache.put(5, newer)
        LibraryIndexCache.put(4, LibraryIndex.of(one, false))
        assertSame(newer, LibraryIndexCache.get(5, false) { error("no build") })
    }

    @Test
    fun prepareGivesTheIndexToOnReady() {
        val ready = java.util.concurrent.CountDownLatch(1)
        var given: LibraryIndex? = null
        LibraryIndexCache.prepare(8, two, false) { given = it; ready.countDown() }
        ready.await(5, java.util.concurrent.TimeUnit.SECONDS)
        assertSame(given, LibraryIndexCache.get(8, false) { error("built twice") })
    }

    @Test
    fun getWaitsForTheBackgroundBuild_anddoesNotBuildAgain() {
        LibraryIndexCache.prepare(7, two, false)
        val index = LibraryIndexCache.get(7, false) { error("built twice") }
        assertEquals(2, index.albums.firstSongs.size)
    }
}
