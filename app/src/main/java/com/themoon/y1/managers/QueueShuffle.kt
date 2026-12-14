package com.themoon.y1.managers

import java.util.Random

/**
 * The order of the play queue when Shuffle changes. The queue is ours: Shuffle On puts the playing entry first and
 * the others after it in random order, Shuffle Off goes back to the order the queue was opened in.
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
