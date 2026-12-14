package com.themoon.y1.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AlbumPlacesTest {
    private fun song(name: String, artist: String, album: String) =
        SongItem(File("/Music/$album/$name.mp3"), name, artist, album, null, null, null)

    private val songs = listOf(
        song("Beta", "Adele", "21"),
        song("Alpha", "Adele", "21"),
        song("Gamma", "Adele", "21"),
        song("One", "Queen", "Jazz"),
    )
    private val trackNumbers = mapOf(songs[0].file.absolutePath to 1, songs[1].file.absolutePath to 2)

    @Test
    fun theAlbumOfAFileIsItsAlbumOfTheIndex() {
        val places = AlbumPlaces.of(AlbumIndex.of(songs, byArtist = true), trackNumbers)
        assertEquals(places.albumOf(songs[0].file), places.albumOf(songs[2].file))
        assertNotEquals(places.albumOf(songs[0].file), places.albumOf(songs[3].file))
        assertEquals(AlbumKey.of(songs[3], byArtist = true), places.albumOf(songs[3].file))
        assertNull(places.albumOf(File("/Music/other.mp3")))
    }

    @Test
    fun oneTitleOfTwoArtistsIsTwoAlbums_alsoWhenTheIndexGroupsByTitle() {
        val hits = listOf(song("A", "Queen", "Greatest Hits"), song("B", "ABBA", "Greatest Hits"), song("C", "Queen", "Greatest Hits"))
        val places = AlbumPlaces.of(AlbumIndex.of(hits, byArtist = false), emptyMap())
        assertEquals(places.albumOf(hits[0].file), places.albumOf(hits[2].file))
        assertNotEquals(places.albumOf(hits[0].file), places.albumOf(hits[1].file))
    }

    @Test
    fun theOrderIsTheTrackOrderOfTheAlbum() {
        val places = AlbumPlaces.of(AlbumIndex.of(songs, byArtist = true), trackNumbers)
        // No track number comes first, then the track numbers
        assertEquals(listOf(songs[2], songs[0], songs[1]).map { it.file }, songs.take(3).map { it.file }.sortedWith(places.order))
    }

    @Test
    fun filesThatTheLibraryDoesNotHaveAreInNameOrder() {
        val places = AlbumPlaces.of(AlbumIndex.of(songs, byArtist = true), trackNumbers)
        val files = listOf(File("/x/b.mp3"), File("/x/A.mp3"), File("/x/c.mp3"))
        assertEquals(listOf("A.mp3", "b.mp3", "c.mp3"), files.sortedWith(places.order).map { it.name })
        assertTrue(places.order.compare(files[0], files[0]) == 0)
    }

    @Test
    fun thePlacesOfAnIndexAreMadeOneTime() {
        val index = AlbumIndex.of(songs, byArtist = true)
        val places = AlbumPlaces.of(index, trackNumbers)
        assertSame(places, AlbumPlaces.of(index, trackNumbers))
        assertNotSame(places, AlbumPlaces.of(AlbumIndex.of(songs, byArtist = true), trackNumbers))
    }
}
