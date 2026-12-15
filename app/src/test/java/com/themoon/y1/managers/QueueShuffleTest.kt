package com.themoon.y1.managers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File
import java.util.Random

class QueueShuffleTest {

    private val album = (1..10).map { "track$it.mp3" }

    @Test
    fun playingEntryComesFirstAndNoEntryIsLost() {
        val shuffled = QueueShuffle.shuffledFrom(album, 7, Random(1))

        assertEquals("track8.mp3", shuffled[0])
        assertEquals(album.sorted(), shuffled.sorted())
    }

    @Test
    fun firstAndLastEntriesCanLead() {
        assertEquals("track1.mp3", QueueShuffle.shuffledFrom(album, 0, Random(2))[0])
        assertEquals("track10.mp3", QueueShuffle.shuffledFrom(album, 9, Random(3))[0])
    }

    @Test
    fun aFileTwiceStaysTwice() {
        val queue = listOf("a.mp3", "b.mp3", "a.mp3", "c.mp3")

        val shuffled = QueueShuffle.shuffledFrom(queue, 2, Random(4))

        assertEquals("a.mp3", shuffled[0])
        assertEquals(queue.sorted(), shuffled.sorted())
    }

    @Test
    fun theSourceQueueIsNotChanged() {
        val queue = ArrayList(album)

        QueueShuffle.shuffledFrom(queue, 4, Random(5))

        assertEquals(album, queue)
    }

    @Test
    fun singleEntryAndEmptyQueue() {
        assertEquals(listOf("only.mp3"), QueueShuffle.shuffledFrom(listOf("only.mp3"), 0))
        assertEquals(emptyList<String>(), QueueShuffle.shuffledFrom(emptyList<String>(), 0))
    }

    @Test
    fun indexInPrefersTheSameObject() {
        val first = File("/Music/a.mp3")
        val second = File("/Music/a.mp3")
        val original = listOf(File("/Music/x.mp3"), first, second)

        assertEquals(2, QueueShuffle.indexIn(original, second))
        assertSame(second, original[QueueShuffle.indexIn(original, second)])
    }

    @Test
    fun indexInFallsBackToAnEqualEntry() {
        // After a restart the queue and the original order are read from separate files: equal, not the same object
        val original = listOf(File("/Music/x.mp3"), File("/Music/a.mp3"))

        assertEquals(1, QueueShuffle.indexIn(original, File("/Music/a.mp3")))
    }

    @Test
    fun indexInMissingEntry() {
        assertEquals(-1, QueueShuffle.indexIn(album, "other.mp3"))
    }

    @Test
    fun shuffleOffRestoresTheOriginalOrder() {
        val original = listOf("a", "b", "c")
        val shuffled = listOf("b", "a", "c")

        assertEquals(original, QueueShuffle.restoredOrder(false, shuffled, original, "b"))
        // Shuffle on keeps the saved order
        assertSame(shuffled, QueueShuffle.restoredOrder(true, shuffled, original, "b"))
        // The original order without the playing entry (an older save): the saved queue
        assertSame(shuffled, QueueShuffle.restoredOrder(false, shuffled, listOf("a", "c"), "b"))
    }

    // Queue entries "album/track"; the album is the text before the slash
    private val albumOf: (String) -> Any? = { it.substringBefore('/') }

    private val threeAlbums = listOf("a/1", "a/2", "a/3", "b/1", "b/2", "c/1", "c/2", "c/3")

    @Test
    fun byAlbumThePlayingAlbumPlaysOnThenTheOthersInTheirOrder() {
        val shuffled = QueueShuffle.shuffledByAlbum(threeAlbums, 3, albumOf, Random(1))

        assertEquals(listOf("b/1", "b/2"), shuffled.take(2))
        assertEquals(threeAlbums.sorted(), shuffled.sorted())
        // Each other album is one block in its track order
        for (album in listOf("a", "c")) {
            val tracks = threeAlbums.filter { it.startsWith(album) }
            val at = shuffled.indexOf(tracks[0])
            assertEquals(tracks, shuffled.subList(at, at + tracks.size))
        }
    }

    @Test
    fun byAlbumTheTracksBeforeThePlayingOneComeLast() {
        val shuffled = QueueShuffle.shuffledByAlbum(threeAlbums, 6, albumOf, Random(2))

        assertEquals(listOf("c/2", "c/3"), shuffled.take(2))
        assertEquals("c/1", shuffled.last())
        assertEquals(threeAlbums.size, shuffled.size)
    }

    @Test
    fun byAlbumGroupsAnAlbumThatIsNotInOneBlock() {
        val queue = listOf("a/1", "b/1", "a/2", "b/2")

        assertEquals(listOf("a/1", "a/2", "b/1", "b/2"), QueueShuffle.shuffledByAlbum(queue, 0, albumOf, Random(3)))
    }

    @Test
    fun byAlbumAnEntryWithNoAlbumIsAnAlbumOfItsOwn() {
        val queue = listOf("x", "y", "z")
        val shuffled = QueueShuffle.shuffledByAlbum(queue, 1, { null }, Random(4))

        assertEquals("y", shuffled[0])
        assertEquals(queue, shuffled.sorted())
    }

    @Test
    fun byAlbumTheOrderOfTheAlbumsChanges() {
        val queue = (1..8).flatMap { album -> listOf("$album/1", "$album/2") }
        val orders = (1..5).map { QueueShuffle.shuffledByAlbum(queue, 0, albumOf, Random(it.toLong())) }.toSet()

        assertEquals(5, orders.size)
    }

    @Test
    fun byAlbumEachAlbumPlaysInItsTrackOrder() {
        // A queue in the order of the titles, as the Songs list: "album/track title"
        val queue = listOf("a/3 Apple", "b/2 Bird", "a/1 Cat", "b/1 Dog", "a/2 Egg")
        val trackOrder = Comparator<String> { x, y -> x.substringAfter('/').compareTo(y.substringAfter('/')) }

        val shuffled = QueueShuffle.shuffledByAlbum(queue, 4, albumOf, Random(5), trackOrder)

        // From track 2 of album a to its end, then album b in its order, then the track of a before the playing one
        assertEquals(listOf("a/2 Egg", "a/3 Apple", "b/1 Dog", "b/2 Bird", "a/1 Cat"), shuffled)
    }
}
