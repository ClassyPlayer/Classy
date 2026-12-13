package com.themoon.y1.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceRecorderTest {
    private val rate = VoiceRecorder.RATE

    /** [seconds] of quiet-room noise (level about 20) with speech-level sound from [from] to [to] seconds. */
    private fun recording(seconds: Double, from: Double, to: Double): ShortArray =
        ShortArray((seconds * rate).toInt()) { i ->
            val t = i.toDouble() / rate
            val level = if (t >= from && t < to) 4000.0 else 20.0
            (level * Math.sin(i * 0.3)).toInt().toShort()
        }

    @Test
    fun trimKeepsTheSpeechAndAMarginAroundIt() {
        val out = VoiceRecorder.trim(recording(6.0, 2.0, 4.0))
        // 2 s of speech and 0.4 s on each side
        assertEquals(2.8, out.size.toDouble() / rate, 0.05)
    }

    @Test
    fun trimStopsAtTheEndsOfTheRecording() {
        val out = VoiceRecorder.trim(recording(3.0, 0.1, 2.9))
        assertEquals(3.0, out.size.toDouble() / rate, 0.05)
    }

    @Test
    fun aRecordingWithNoSpeechGivesNothing() {
        assertEquals(0, VoiceRecorder.trim(recording(4.0, 9.0, 9.0)).size)
        assertEquals(0, VoiceRecorder.trim(ShortArray(100)).size)
    }

    @Test
    fun writeWavMakesA16kHzMonoFile() {
        val f = File.createTempFile("voice", ".wav")
        try {
            VoiceRecorder.writeWav(f, ShortArray(1600) { it.toShort() })
            val b = f.readBytes()
            assertEquals(44 + 3200, b.size)
            assertEquals("RIFF", String(b, 0, 4))
            assertEquals("WAVEfmt ", String(b, 8, 8))
            // Sample rate 16000 = 0x3E80, little endian, at byte 24
            assertEquals(0x80, b[24].toInt() and 0xFF)
            assertEquals(0x3E, b[25].toInt() and 0xFF)
            assertTrue(String(b, 36, 4) == "data")
        } finally {
            f.delete()
        }
    }
}
