package com.themoon.y1.voice

import com.themoon.y1.models.AlbumTrackOrder
import com.themoon.y1.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class VoiceTargetsTest {
    private fun song(path: String, title: String, artist: String, album: String) = SongItem(File(path), title, artist, album)

    private fun albums(songs: List<SongItem>, songsToo: Boolean = true) =
        VoiceTargets.albums(songs, false, AlbumTrackOrder.songs(mapOf("/m/b" to 1, "/m/a" to 2)), songsToo)

    @Test
    fun anAlbumHasItsSongsInTrackOrder() {
        val album = albums(listOf(song("/m/a", "Two", "Muse", "Album"), song("/m/b", "One", "Muse", "Album"))).single()
        assertEquals(listOf("/m/b", "/m/a"), album.files.map { it.path })
        assertEquals("Muse – Album", album.item.label)
    }

    @Test
    fun ofTwoEditionsTheShorterNameIsKept() {
        val found = albums(listOf(song("/m/a", "X", "Taco", "Trójkąt (2024 Remaster)"), song("/m/b", "X", "Taco", "Trójkąt"), song("/m/c", "X", "Other", "Trójkąt (Live)")))
        assertEquals(listOf("Trójkąt", "Trójkąt (Live)"), found.map { it.item.name })
    }

    @Test
    fun aSingleWithTheNameOfItsSongIsOnlyTheSong() {
        val songs = listOf(song("/m/a", "IRIS OUT", "Yonezu", "Iris Out"), song("/m/b", "X", "Y", "Unknown Album"))
        assertEquals(0, albums(songs).size)
        assertEquals(1, albums(songs, songsToo = false).size)
    }

    @Test
    fun aSongPlaysInItsAlbumOrWithItsArtist() {
        val songs = listOf(
            song("/m/a", "Two", "Muse", "Album"), song("/m/x", "Other", "Muse", "Second"), song("/m/b", "One", "Muse feat. X", "album"),
            song("/m/y", "Loose", "Muse", "Unknown Album")
        )
        fun queue(track: Int, inAlbum: Boolean) = VoiceTargets.songQueue(songs, track, inAlbum, false, AlbumTrackOrder.songs(mapOf("/m/b" to 1, "/m/a" to 2)))
        assertEquals(listOf(2, 0), queue(0, inAlbum = true))
        assertEquals(listOf(0, 1, 3), queue(0, inAlbum = false))
        // No album: the artist
        assertEquals(listOf(0, 1, 3), queue(3, inAlbum = true))
    }

    @Test
    fun anAudiobookIsOneBookOfOneAuthor() {
        val books = VoiceTargets.audiobooks(listOf(
            song("/a/Emma/2", "2", "Austen", "Emma"), song("/a/Emma/1", "1", "Austen", "Emma"), song("/a/x", "x", "Unknown Author", "Solo")
        )) { files -> files.sortedBy { it.path } }
        assertEquals(listOf("Emma" to "Austen", "Solo" to ""), books.map { it.item.name to it.item.by })
        assertEquals(listOf("/a/Emma/1", "/a/Emma/2"), books[0].files.map { it.path })
    }

    @Test
    fun theCommonFolderOfABookWithDiscs() {
        assertEquals("/a/Emma", VoiceTargets.commonFolder(listOf(File("/a/Emma/CD1/1"), File("/a/Emma/CD2/1")))?.path)
        assertEquals("/a/Emma", VoiceTargets.commonFolder(listOf(File("/a/Emma/1")))?.path)
        assertEquals(null, VoiceTargets.commonFolder(emptyList()))
    }
}
