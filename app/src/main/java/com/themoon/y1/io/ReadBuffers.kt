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
     */
    fun <T> read(file: File, use: (ByteArray, Int) -> T): T? {
        val length = file.length()
        if (length <= 0 || length > Int.MAX_VALUE) return null
        val buffer = take(length.toInt())
        try {
            var count = 0
            FileInputStream(file).use { input ->
                while (count < length) {
                    val n = input.read(buffer, count, length.toInt() - count)
                    if (n < 0) break
                    count += n
                }
            }
            return if (count > 0) use(buffer, count) else null
        } finally {
            give(buffer)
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
