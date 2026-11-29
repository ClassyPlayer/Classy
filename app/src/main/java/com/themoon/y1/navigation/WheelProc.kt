package com.themoon.y1.navigation

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * The wheel controller's files in /proc, for the pad wheel ([PadWheel]), the games
 * ([com.themoon.y1.games.WheelSensor]) and Wheel Test ([com.themoon.y1.views.WheelTestView]).
 */
object WheelProc {
    /**
     * The test mode (the Y2 kernel; on the Y1 from y1_testadc.ko, tools/y1_wheel): write 1 or 0 to switch it on or off;
     * read the mask of the touch pads under the thumb (decimal), or "Not in test mode". Writable by every app.
     */
    val TEST_MODE = File("/proc/tpd_testAdcCh")

    /**
     * The controller's own angle (Y2 with the Classy wheel firmware, y2_wheelangle.ko, tools/y2_wheel): 0..199
     * ([PadAngle]), or -1 with no thumb. Only in the test mode.
     */
    val ANGLE = File("/proc/tpd_wheelAngle")

    /** Switches the test mode on or off; false without the file, or when the write fails. */
    fun setTestMode(on: Boolean): Boolean {
        if (!TEST_MODE.exists()) return false
        return try {
            FileOutputStream(TEST_MODE).use { it.write(if (on) '1'.code else '0'.code) }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * The number in the first [length] bytes of [bytes]: decimal digits, with white space around them; -1 for anything
     * else ("Not in test mode", "-1", a number too large).
     */
    fun parse(bytes: ByteArray, length: Int): Int {
        var i = 0
        while (i < length && bytes[i].toInt().toChar().isWhitespace()) i++
        val start = i
        var value = 0
        while (i < length && bytes[i] in '0'.code.toByte()..'9'.code.toByte()) {
            if (value > (Int.MAX_VALUE - 9) / 10) return -1
            value = value * 10 + (bytes[i] - '0'.code.toByte())
            i++
        }
        if (i == start) return -1
        while (i < length) if (!bytes[i++].toInt().toChar().isWhitespace()) return -1
        return value
    }

    /**
     * Reads [file] again and again: one open file, a seek to the start for each read (the kernel makes the text at a
     * read from the start). For one thread; [close] it at the end.
     */
    class Reader(file: File) : Closeable {
        private val input: RandomAccessFile? = try {
            if (file.exists()) RandomAccessFile(file, "r") else null
        } catch (_: Exception) {
            null
        }
        private val buffer = ByteArray(32)

        /** False when the file could not be opened: then each read gives -1. */
        val isOpen: Boolean get() = input != null

        /** The number in the file now ([parse]), or -1. */
        fun read(): Int {
            val f = input ?: return -1
            return try {
                f.seek(0)
                val n = f.read(buffer)
                if (n > 0) parse(buffer, n) else -1
            } catch (_: Exception) {
                -1
            }
        }

        override fun close() {
            try {
                input?.close()
            } catch (_: Exception) {}
        }
    }
}
