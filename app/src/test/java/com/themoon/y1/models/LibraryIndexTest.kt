package com.themoon.y1.models

import com.themoon.y1.models.LibraryIndex.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LibraryIndexTest {

    private var n = 0
    private fun song(
        title: String, artist: String, album: String, albumArtist: String = "", genre: String = "Pop",
        year: String = "2020", composer: String = "", mood: String = "", compilation: Boolean = false,
    ) = SongItem(File("/Music/${n++}.mp3"), title, artist, album, year, genre, albumArtist, composer).also {
        it.mood = mood
        it.isCompilation = compilation
    }

    private val library = listOf(
        song("b", "The Beatles", "Abbey Road", genre = "Rock;Pop", composer = "Lennon"),
        song("A", "the beatles", "abbey road ", genre = "rock", composer = "lennon"),
        song("c", "Beau Black;Alex Cartana", "Duets", "Beau Black", mood = "Happy;calm"),
        song("d", "Alex Cartana", "Solo", year = "1999", mood = "happy"),
        song("e", "ΣΙΣΥΦΟΣ", "Ελληνικά", genre = "Λαϊκά"),
        song("f", "σισυφος", "ελληνικά", genre = "λαϊκά"),
        song("g", "Kygo", "Hits 2016", "Various Artists", compilation = true),
        song("h", "Sia", "Hits 2016", "Various Artists", genre = "", year = "", compilation = true),
        song("i", "", "", ""),
        song("j", "İlhan", "İstanbul", genre = "Türk"),
        song("k", "ilhan", "istanbul", genre = "türk"),
        song("a", "AC/DC", "Back in Black", "AC/DC", genre = "Hard Rock; Rock"),
        // The constructor puts names in place of blank tags; a scan sets the tags as the file has them.
        blank(""),
        blank(" "),
    )

    private fun blank(value: String) = song("blank '$value'", "x", "x").also {
        it.artist = value
        it.album = value
        it.year = value
        it.albumArtist = value
        it.composer = value
    }
    private val index = LibraryIndex.of(library, byArtist = false)

    /** Each tag value of the library, as written and in other cases, with spaces around, and some that no song has. */
    private fun targets(values: List<String>): List<String> =
        (values + values.map { it.uppercase() } + values.map { it.lowercase() } + values.map { " $it " } +
            listOf("", " ", "Nobody", "Sisyphos")).distinct()

    private fun assertSameSongs(field: Field, values: List<String>, matches: (SongItem, String) -> Boolean) {
        for (t in targets(values)) {
            val all = library.filter { matches(it, t) }
            val fromIndex = index.songs(field, t).filter { matches(it, t) }
            assertEquals("$field '$t'", all, fromIndex)
        }
    }

    @Test
    fun theShortListsHaveEachSongThatMatches_inLibraryOrder() {
        val artists = library.flatMap { ArtistNames.split(it.artist) + it.artist }
        val albumArtists = library.flatMap { ArtistNames.split(it.albumArtist) + it.albumArtist }
        assertSameSongs(Field.TRACK_ARTIST, artists) { s, t -> s.matchesArtist(t, trackArtist = true) }
        assertSameSongs(Field.ALBUM_ARTIST, albumArtists) { s, t -> s.matchesArtist(t, trackArtist = false) }
        assertSameSongs(Field.GENRE, library.flatMap { it.getGenres() }) { s, t -> s.matchesGenre(t) }
        assertSameSongs(Field.MOOD, library.flatMap { it.getMoods() }) { s, t -> s.matchesMood(t) }
        assertSameSongs(Field.ALBUM, library.map { it.album }) { s, t -> AlbumKey.matches(s, t, "") }
        assertSameSongs(Field.YEAR, library.map { it.year }) { s, t -> s.year == t }
        assertSameSongs(Field.COMPOSER, library.map { it.composer }) { s, t -> s.composer == t }
    }

    @Test
    fun aSongIsInAListOnlyOnce() {
        // "Rock;rock"-like tags and the whole tag that is also its one name
        assertEquals(2, index.songs(Field.TRACK_ARTIST, "the beatles").size)
        assertEquals(3, index.songs(Field.GENRE, "ROCK").size)
    }

    @Test
    fun theNameListsAreTheListsOfAllSongs() {
        for (type in listOf("ARTIST", "TRACK_ARTIST", "GENRE", "YEAR", "COMPOSER", "MOOD")) {
            assertEquals(type, LibraryIndex.names(type, library), index.names(type))
        }
        assertEquals(
            LibraryIndex.names("TRACK_ARTIST", library.filter { !it.isCompilation }),
            index.names("TRACK_ARTIST", hideCompilationTracks = true)
        )
        // Only the track artists leave out the compilation tracks
        assertEquals(index.names("GENRE"), index.names("GENRE", hideCompilationTracks = true))
    }

    @Test
    fun names_artistsOnceIgnoringCase_inIpodOrder() {
        val artists = LibraryIndex.names("TRACK_ARTIST", library)
        assertEquals(1, artists.count { it.equals("The Beatles", ignoreCase = true) })
        // The first spelling stays; "The Beatles" sorts as "Beatles", just before "Beau Black"
        assertEquals(artists.indexOf("The Beatles") + 1, artists.indexOf("Beau Black"))
        assertTrue(artists.indexOf("AC/DC") < artists.indexOf("Alex Cartana"))
        assertEquals(1, LibraryIndex.names("MOOD", library).count { it.equals("happy", ignoreCase = true) })
    }

    @Test
    fun byTitleIsAllSongsInTitleOrder_andCompilationsAreTheCompilationSongs() {
        assertEquals(library.sortedWith(LibraryIndex.TITLE_ORDER), index.byTitle)
        assertEquals(listOf("g", "h"), index.compilations.map { it.title })
        assertEquals(library.size, index.size)
    }

    @Test
    fun foldIsEqualsIgnoringCase() {
        val words = listOf("Σ", "ς", "σ", "İ", "i", "I", "ı", "ß", "SS", "Ǆ", "ǅ", "ǆ", "K", "k", "K")
        for (a in words) for (b in words) {
            assertEquals("$a / $b", a.equals(b, ignoreCase = true), LibraryIndex.fold(a) == LibraryIndex.fold(b))
        }
    }
}
