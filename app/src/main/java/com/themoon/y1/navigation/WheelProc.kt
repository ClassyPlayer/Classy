package com.themoon.y1.navigation

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import com.themoon.y1.games.WheelGeometry
import com.themoon.y1.games.WheelPads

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
     * Where the thumb is, from the pad signals (Y2 with the Classy wheel firmware, y2_wheelangle.ko, tools/y2_wheel):
     * 0..599 ([PadAngle]), or -1 with no thumb. Only in the test mode.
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

/**
 * Where the thumb is, for every user of the wheel ([PadWheel] and the games): the controller's own angle when the
 * player has it ([WheelProc.ANGLE], [PadAngle]: Y2 with the Classy wheel firmware), else the pad mask
 * ([WheelProc.TEST_MODE], [PadDecoder]). Both need the test mode on. One for each poll thread; [close] it at the end.
 * It gives each mask to [TestModeGuard] (with the angle: the mask only while the angle shows a thumb).
 */
class PadSource private constructor(val useAngle: Boolean) : Closeable {
    /** Positions a turn: [PadAngle.POSITIONS] with the angle, else [PadDecoder.POSITIONS]. */
    val positionsPerTurn = if (useAngle) PadAngle.POSITIONS else PadDecoder.POSITIONS
    /** Positions for each mask position: the geometry's values ([WheelGeometry]) are in mask positions. */
    val scale = positionsPerTurn / PadDecoder.POSITIONS
    /** The smallest change of the position (3 with the angle: one angle step). */
    val stepPositions = if (useAngle) PadAngle.POSITIONS / PadAngle.STEPS else 1
    private val file = WheelProc.Reader(if (useAngle) WheelProc.ANGLE else WheelProc.TEST_MODE)
    /** With the angle: the mask, for [TestModeGuard] (the angle also shows the thumb when the controller is back to steps). */
    private val maskFile = if (useAngle) WheelProc.Reader(WheelProc.TEST_MODE) else null
    private val decoder = PadDecoder.Reader()

    /** A follower for these positions, with their dead band and jump limit. */
    fun follower(): PadFollower = follower(useAngle)

    /**
     * The position now, or [PadDecoder.NONE] with no thumb. [near]: the followed position (with the mask, two fingers
     * make two groups of pads: the one near it), or [PadDecoder.NONE].
     */
    fun read(near: Int): Int {
        val value = file.read()
        if (!useAngle) {
            TestModeGuard.onMask(value)
            return decoder.read(value.coerceAtLeast(0), near)
        }
        val position = PadAngle.position(value)
        if (position != PadDecoder.NONE) maskFile?.let { TestModeGuard.onMask(it.read()) }
        return position
    }

    override fun close() {
        file.close()
        maskFile?.close()
    }

    companion object {
        /**
         * With the angle: the followed position stays this many positions behind the thumb (1.8°). A still thumb changes
         * the angle by 1–2 steps (measured on a Y2).
         */
        const val ANGLE_DEAD_POSITIONS = 3

        /** The angle when this player has it, else the pad mask. */
        fun open(): PadSource = PadSource(WheelProc.ANGLE.exists())

        /** A follower for the positions of the angle ([useAngle]) or of the mask. */
        fun follower(useAngle: Boolean): PadFollower {
            val perTurn = if (useAngle) PadAngle.POSITIONS else PadDecoder.POSITIONS
            val jump = WheelPads.geometry.jumpPositions * (perTurn / PadDecoder.POSITIONS)
            return PadFollower(perTurn, if (useAngle) ANGLE_DEAD_POSITIONS else 1, jump)
        }
    }
}
