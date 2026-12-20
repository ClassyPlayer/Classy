package com.themoon.y1.managers

import java.util.Random

/**
 * The order of the play queue when Shuffle changes. The queue is ours: Shuffle Songs puts the playing entry first and
 * the others after it in random order, Shuffle Albums puts the albums in random order ([shuffledByAlbum]), Shuffle Off
 * goes back to the order the queue was opened in.
 */
object QueueShuffle {

    /**
     * Entry [index] of [queue] first, every other entry after it in random order. By index, not by `equals`, so a
     * queue with one file twice keeps both.
     */
    fun <T> shuffledFrom(queue: List<T>, index: Int, random: Random = Random()): ArrayList<T> {
        val rest = ArrayList<T>(queue.size)
        for (i in queue.indices) if (i != index) rest.add(queue[i])
        java.util.Collections.shuffle(rest, random)
        val result = ArrayList<T>(queue.size)
        if (index in queue.indices) result.add(queue[index])
        result.addAll(rest)
        return result
    }

    /**
     * Shuffle by album, as on the iPod classic: the album of entry [index] plays on in its order from that entry,
     * then the other albums follow in random order, each in its order. The entries of the playing album that are
     * before entry [index] come last. [albumOf] gives the album of an entry; null = no album known, the entry is
     * then an album of its own. [albumOrder] is the order of the entries of one album (the track order); with
     * null, or for entries that it does not tell apart, the order they have in [queue].
     */
    fun <T> shuffledByAlbum(
        queue: List<T>, index: Int, albumOf: (T) -> Any?, random: Random = Random(), albumOrder: Comparator<T>? = null
    ): ArrayList<T> {
        if (index !in queue.indices) return ArrayList(queue)
        val albums = LinkedHashMap<Any, ArrayList<Int>>()
        var playing: ArrayList<Int>? = null
        for (i in queue.indices) {
            val entries = albums.getOrPut(albumOf(queue[i]) ?: Any()) { ArrayList() }
            entries.add(i)
            if (i == index) playing = entries
        }
        if (albumOrder != null) {
            // A stable sort: equal entries keep their queue order
            for (entries in albums.values) entries.sortWith(Comparator { a, b -> albumOrder.compare(queue[a], queue[b]) })
        }
        val others = albums.values.filter { it !== playing }.toMutableList()
        java.util.Collections.shuffle(others, random)
        val result = ArrayList<T>(queue.size)
        val own = playing ?: ArrayList()
        val at = own.indexOf(index)
        for (k in at until own.size) result.add(queue[own[k]])
        for (album in others) for (i in album) result.add(queue[i])
        for (k in 0 until at) result.add(queue[own[k]])
        return result
    }

    /**
     * The place of [current] in [original]: the same object first (the two lists share their entries after a queue
     * is opened), else the first equal one (after a restart each list is read from its own file); -1 when absent.
     */
    fun <T> indexIn(original: List<T>, current: T): Int {
        for (i in original.indices) if (original[i] === current) return i
        return original.indexOf(current)
    }

    /**
     * The queue to restore: with Shuffle off, the [original] order when it holds the [playing] entry, also when the
     * saved [queue] is shuffled (Shuffle went off while the card was out, or an older build did not reorder the
     * queue); otherwise the saved [queue].
     */
    fun <T> restoredOrder(shuffle: Boolean, queue: List<T>, original: List<T>, playing: T): List<T> =
        if (!shuffle && original != queue && playing in original) original else queue
}
