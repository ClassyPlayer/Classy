package com.themoon.y1.io

import java.io.File
import java.io.FileInputStream

/**
 * Reads small files into arrays that are used again. The Dalvik heap of Android 4.4 does not move objects: some time
 * after the start it has no free block of 10 KB in one piece. A new array for each file ([File.readBytes]) then needs
 * a blocking GC (~95 ms on the Y2), or two when the heap must grow. A buffer that stays needs none.
 *
 * [keep] buffers of [size] bytes stay, one for each thread that reads at the same time. A larger file, or one more
 * thread, gets an array for that read only.
 */
class ReadBuffers(private val size: Int, private val keep: Int) {
    private val free = ArrayList<ByteArray>(keep)

    /**
     * Gives the bytes of [file] and their count to [use] and returns its result; null for an empty or missing file.
     * The array is longer than the file and is only valid during [use]: a caller must not keep it.
     *
     * The file is read to its end, as [File.readBytes] does: a file that another thread wrote again after its length
     * was read is not cut at the old length. Bytes that do not fit get a larger array for that read only.
     */
    fun <T> read(file: File, use: (ByteArray, Int) -> T): T? {
        val length = file.length()
        if (length <= 0 || length > Int.MAX_VALUE) return null
        val first = take(length.toInt())
        try {
            var buffer = first
            var count = 0
            FileInputStream(file).use { input ->
                while (true) {
                    if (count == buffer.size) {
                        // Full: only a file that grew has one more byte
                        val next = input.read()
                        if (next < 0) break
                        buffer = buffer.copyOf(buffer.size * 2)
                        buffer[count++] = next.toByte()
                    }
                    val n = input.read(buffer, count, buffer.size - count)
                    if (n < 0) break
                    count += n
                }
            }
            return if (count > 0) use(buffer, count) else null
        } finally {
            give(first)
        }
    }

    private fun take(length: Int): ByteArray {
        if (length > size) return ByteArray(length)
        synchronized(free) {
            if (free.isNotEmpty()) return free.removeAt(free.size - 1)
        }
        return ByteArray(size)
    }

    private fun give(buffer: ByteArray) {
        if (buffer.size != size) return
        synchronized(free) {
            if (free.size < keep) free.add(buffer)
        }
    }
}
