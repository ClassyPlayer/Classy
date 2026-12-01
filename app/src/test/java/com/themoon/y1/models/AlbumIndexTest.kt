package com.themoon.y1.models

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AlbumIndexTest {
    @After
    fun resetGroupAlbums() {
        AlbumKey.byArtist = false
    }

    private fun song(name: String, artist: String, album: String, albumArtist: String? = null) =
        SongItem(File("/Music/$album/$name.mp3"), name, artist, album, null, null, albumArtist)

    private val songs = listOf(
        song("1", "Adele", "21"),
        song("2", "Adele", "21"),
        song("1", "Various", "Hits", "Various Artists"),
        song("1", "Other", "21"),
        song("3", "Adele", "21"),
    )

    @Test
    fun firstSongsAreTheFirstSongOfEachAlbum_asAlbumKeySays() {
        assertEquals(AlbumKey.firstSongPerAlbum(songs), AlbumIndex.of(songs, byArtist = false).firstSongs)
        AlbumKey.byArtist = true
        val byArtist = AlbumIndex.of(songs, byArtist = true)
        assertEquals(AlbumKey.firstSongPerAlbum(songs), byArtist.firstSongs)
        assertEquals(3, byArtist.firstSongs.size)
        assertTrue(byArtist.byArtist)
    }

    @Test
    fun groupAlbumsIsAParameter_notTheSettingNow() {
        AlbumKey.byArtist = false
        val index = AlbumIndex.of(songs, byArtist = true)
        assertEquals(3, index.firstSongs.size)
        assertEquals(3, index.counts[AlbumKey.of("21", "Adele", byArtist = true)])
        assertFalse(AlbumIndex.of(songs, byArtist = false).byArtist)
    }

    @Test
    fun countsAndFilesByAlbumKey() {
        val index = AlbumIndex.of(songs, byArtist = true)
        assertEquals(3, index.counts[AlbumKey.of("21", "Adele", byArtist = true)])
        assertEquals(1, index.counts[AlbumKey.of("21", "Other", byArtist = true)])
        assertEquals(
            listOf(File("/Music/21/1.mp3"), File("/Music/21/2.mp3"), File("/Music/21/3.mp3")),
            index.files[AlbumKey.of("21", "Adele", byArtist = true)]
        )
        // By title: all 4 songs of "21" are one album
        val byTitle = AlbumIndex.of(songs, byArtist = false)
        assertEquals(4, byTitle.counts[AlbumKey.of("21", "", byArtist = false)])
        assertNull(byTitle.counts["21"])
    }
}
