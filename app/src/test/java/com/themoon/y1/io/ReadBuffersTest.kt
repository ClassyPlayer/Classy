package com.themoon.y1.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReadBuffersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file(name: String, size: Int): File =
        folder.newFile(name).apply { writeBytes(ByteArray(size) { (it * 7 + size).toByte() }) }

    private fun bytes(buffers: ReadBuffers, file: File): ByteArray? =
        buffers.read(file) { data, length -> data.copyOf(length) }

    @Test
    fun givesTheBytesOfTheFile() {
        val buffers = ReadBuffers(64, 1)
        for (size in listOf(1, 63, 64)) {
            val f = file("f$size", size)
            assertArrayEquals(f.readBytes(), bytes(buffers, f))
        }
    }

    @Test
    fun aShorterFileAfterALongerOneHasOnlyItsOwnBytes() {
        val buffers = ReadBuffers(64, 1)
        bytes(buffers, file("long", 60))
        val short = file("short", 10)
        assertEquals(10, buffers.read(short) { _, length -> length })
        assertArrayEquals(short.readBytes(), bytes(buffers, short))
    }

    @Test
    fun theSameArrayIsUsedAgain() {
        val buffers = ReadBuffers(64, 1)
        val first = buffers.read(file("a", 20)) { data, _ -> data }
        val second = buffers.read(file("b", 30)) { data, _ -> data }
        assertSame(first, second)
    }

    @Test
    fun aFileLargerThanTheBufferIsReadWhole() {
        val buffers = ReadBuffers(64, 1)
        val large = file("large", 200)
        assertArrayEquals(large.readBytes(), bytes(buffers, large))
        // and its array does not take the place of the buffer
        val first = buffers.read(file("a", 20)) { data, _ -> data }
        assertEquals(64, first!!.size)
    }

    /** [file] as a reader sees it that got [length] before another thread wrote the file again. */
    private fun withOldLength(file: File, length: Long): File = object : File(file.path) {
        override fun length(): Long = length
    }

    @Test
    fun aFileThatGrewAfterItsLengthWasReadIsReadWhole() {
        val buffers = ReadBuffers(64, 1)
        val kept = buffers.read(file("a", 20)) { data, _ -> data }
        // it fits in the buffer: the same array
        val grown = file("grown", 30)
        assertSame(kept, buffers.read(withOldLength(grown, 10)) { data, _ -> data })
        assertArrayEquals(grown.readBytes(), bytes(buffers, withOldLength(grown, 10)))
        // it does not fit: a larger array for that read, and the buffer stays
        val large = file("large", 200)
        assertArrayEquals(large.readBytes(), bytes(buffers, withOldLength(large, 10)))
        assertArrayEquals(large.readBytes(), bytes(buffers, withOldLength(large, 100)))
        assertSame(kept, buffers.read(file("b", 20)) { data, _ -> data })
    }

    @Test
    fun aFileThatBecameShorterHasOnlyItsOwnBytes() {
        val buffers = ReadBuffers(64, 1)
        val short = file("short", 10)
        assertArrayEquals(short.readBytes(), bytes(buffers, withOldLength(short, 30)))
        assertArrayEquals(short.readBytes(), bytes(buffers, withOldLength(short, 100)))
    }

    @Test
    fun anEmptyOrMissingFileGivesNull() {
        val buffers = ReadBuffers(64, 1)
        assertNull(buffers.read(folder.newFile("empty")) { _, _ -> "used" })
        assertNull(buffers.read(File(folder.root, "missing")) { _, _ -> "used" })
    }

    @Test
    fun aReadInsideAReadGetsAnotherArray() {
        val buffers = ReadBuffers(64, 2)
        val a = file("a", 20)
        val b = file("b", 30)
        buffers.read(a) { outer, _ ->
            buffers.read(b) { inner, length ->
                assertNotSame(outer, inner)
                assertArrayEquals(b.readBytes(), inner.copyOf(length))
            }
            // the outer bytes are still those of the first file
            assertArrayEquals(a.readBytes(), outer.copyOf(20))
        }
    }

    @Test
    fun theBufferComesBackWhenTheUseThrows() {
        val buffers = ReadBuffers(64, 1)
        var first: ByteArray? = null
        try {
            buffers.read<Unit>(file("a", 20)) { data, _ ->
                first = data
                throw IllegalStateException("decode failed")
            }
        } catch (expected: IllegalStateException) {
        }
        assertSame(first, buffers.read(file("b", 20)) { data, _ -> data })
    }
}
