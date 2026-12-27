package com.themoon.y1.voice

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * How names with Chinese characters are said: [japanese] (the readings are kana) or Chinese (pinyin with no tones).
 * The file is made by `tools/voice_search/build_readings.py`: one entry on a line, sorted by its bytes. It stays on the
 * storage ([open] maps it into the address space), and [find] goes to its entry by halves, so it needs no heap.
 */
class VoiceDictionary(private val data: ByteBuffer, val japanese: Boolean) {

    /** One reading of a name: its [parts] (a family name and a given name, or one part). */
    class Reading(val parts: List<String>)

    /** The readings of one [word] (no spaces, at least one Chinese character), the most usual first. None when a character is not known. */
    fun read(word: String): List<Reading> = (if (japanese) readJapanese(word) else readChinese(word)).distinctBy { it.parts }.take(MAX_READINGS)

    private fun readJapanese(word: String): List<Reading> {
        val whole = find(word)
        // The full name of a known person
        whole?.column(FULL)?.firstOrNull()?.let { full -> return listOf(Reading(full.split(' '))) }
        val person = (whole?.column(GIVEN).orEmpty() + whole?.column(FAMILY).orEmpty()).map { Reading(listOf(it)) } + person(word)
        val text = segments(word)?.let { vary(it, "") }.orEmpty()
        // "記憶" is a word; "米津玄師" is no word, but its characters have readings too
        return if (whole?.column(WORD).orEmpty().isNotEmpty()) text + person else if (person.isNotEmpty()) person + text.take(1) else text
    }

    /** [word] as a family name and a given name (also in kana: 宇多田ヒカル). Most family names have two characters. */
    private fun person(word: String): List<Reading> {
        for (length in FAMILY_LENGTHS) {
            if (length >= word.length) continue
            val family = find(word.substring(0, length))?.column(FAMILY).orEmpty()
            if (family.isEmpty()) continue
            val rest = word.substring(length)
            val given = if (rest.none { isIdeograph(it) }) listOf(rest).filter { it.length > 1 } else find(rest)?.let { it.column(GIVEN).take(2) + it.column(FAMILY).take(1) + it.column(GIVEN).drop(2) }.orEmpty()
            if (given.isEmpty()) continue
            return PAIRS.mapNotNull { (f, g) -> Reading(listOf(family.getOrNull(f) ?: return@mapNotNull null, given.getOrNull(g) ?: return@mapNotNull null)) }
        }
        return emptyList()
    }

    private fun readChinese(word: String): List<Reading> {
        // Kana: the name is Japanese
        if (!word.all { isIdeograph(it) }) return emptyList()
        val text = vary(segments(word) ?: return emptyList(), " ")
        // A name has two to four characters, and the family name is the first one
        if (word.length !in 2..4) return text
        return text.map { r ->
            val syllables = r.parts[0].split(' ')
            Reading(listOf(syllables[0], syllables.drop(1).joinToString(" ")))
        }
    }

    /**
     * The longest entries that [word] is made of, each with its readings. An entry can start with kana (お巡り); other
     * kana stays as it is. Null when a character is not known.
     */
    private fun segments(word: String): List<List<String>>? {
        val out = ArrayList<List<String>>()
        var i = 0
        while (i < word.length) {
            var end = minOf(word.length, i + MAX_KEY)
            while (end > i) {
                val found = find(word.substring(i, end))?.column(WORD).orEmpty()
                if (found.isNotEmpty()) {
                    out.add(found)
                    break
                }
                end--
            }
            if (end == i) {
                if (isIdeograph(word[i])) return null
                out.add(listOf(word[i].toString()))
                end++
            }
            i = end
        }
        return out
    }

    /** The first reading of all [segments], then with the second or third one in one place. */
    private fun vary(segments: List<List<String>>, between: String): List<Reading> {
        val first = segments.map { it[0] }
        val out = arrayListOf(Reading(listOf(first.joinToString(between))))
        for ((i, readings) in segments.withIndex()) for (other in readings.drop(1)) {
            if (out.size == MAX_READINGS) return out
            out.add(Reading(listOf(first.toMutableList().also { it[i] = other }.joinToString(between))))
        }
        return out
    }

    // ---- The file

    private class Entry(private val columns: List<String>) {
        fun column(i: Int): List<String> = columns.getOrNull(i)?.takeIf { it.isNotEmpty() }?.split(',').orEmpty()
    }

    private fun find(key: String): Entry? {
        val wanted = key.toByteArray(Charsets.UTF_8)
        var low = 0
        var high = data.limit()
        while (low < high) {
            // The line that has the middle in it
            var start = (low + high) ushr 1
            while (start > low && data.get(start - 1) != NEW_LINE) start--
            val order = compare(start, wanted)
            if (order == 0) return Entry(line(start + wanted.size + 1))
            if (order > 0) high = start
            else {
                while (start < high && data.get(start) != NEW_LINE) start++
                low = start + 1
            }
        }
        return null
    }

    /** The key of the line at [start] against [wanted]: below 0 when it comes before it. */
    private fun compare(start: Int, wanted: ByteArray): Int {
        val limit = data.limit()
        for (i in wanted.indices) {
            if (start + i >= limit) return -1
            val b = data.get(start + i)
            if (b == TAB || b == NEW_LINE) return -1
            if (b != wanted[i]) return (b.toInt() and 0xff) - (wanted[i].toInt() and 0xff)
        }
        if (start + wanted.size >= limit) return -1
        return if (data.get(start + wanted.size) == TAB) 0 else 1
    }

    private fun line(start: Int): List<String> {
        var end = start
        while (end < data.limit() && data.get(end) != NEW_LINE) end++
        val bytes = ByteArray(end - start) { data.get(start + it) }
        return String(bytes, Charsets.UTF_8).split('\t')
    }

    companion object {
        /** As in build_readings.py. */
        private const val MAX_KEY = 8
        private const val MAX_READINGS = 4
        private const val WORD = 0
        private const val FAMILY = 1
        private const val GIVEN = 2
        private const val FULL = 3
        private val FAMILY_LENGTHS = intArrayOf(2, 3, 1, 4)
        /** The places of the family and the given name in their readings: the pairs to try, the most usual first. */
        private val PAIRS = listOf(0 to 0, 0 to 1, 1 to 0, 0 to 2, 2 to 0)
        private const val NEW_LINE = '\n'.code.toByte()
        private const val TAB = '\t'.code.toByte()

        fun open(file: File, japanese: Boolean): VoiceDictionary =
            RandomAccessFile(file, "r").use { VoiceDictionary(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()), japanese) }

        /** A Chinese character, also the sign that repeats one (奈々). */
        fun isIdeograph(c: Char): Boolean = c in '\u3400'..'\u4dbf' || c in '\u4e00'..'\u9fff' || c in '\uf900'..'\ufaff' || c == '々'
    }
}
