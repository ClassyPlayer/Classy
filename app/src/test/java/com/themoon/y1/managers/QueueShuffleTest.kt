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
}
