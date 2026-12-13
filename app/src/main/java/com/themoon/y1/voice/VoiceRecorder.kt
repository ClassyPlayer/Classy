package com.themoon.y1.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Records the microphone (16 kHz, mono) from [start] to [stop]. The microphone is open only between the two. */
class VoiceRecorder {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    /** The samples of the recording that runs. Each recording has its own list: a late reader of an old one cannot add to it. */
    private var chunks = ArrayList<ShortArray>()

    /** False when the player has no microphone, or another app has it. */
    @SuppressLint("MissingPermission") // RECORD_AUDIO is in the manifest; the players have no run-time permissions (API 17, 19)
    fun start(): Boolean {
        if (running) return true
        return try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return false
            val r = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE) * 2)
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                r.release()
                return false
            }
            r.startRecording()
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                r.release()
                return false
            }
            val mine = ArrayList<ShortArray>()
            chunks = mine
            record = r
            running = true
            thread = Thread({ read(r, mine) }, "VoiceRecorder").also { it.start() }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "start: $t")
            false
        }
    }

    private fun read(r: AudioRecord, into: ArrayList<ShortArray>) {
        val buf = ShortArray(RATE / 10)
        var total = 0
        while (running && total < MAX_SAMPLES) {
            val n = try { r.read(buf, 0, buf.size) } catch (_: Throwable) { -1 }
            if (n <= 0) break
            synchronized(into) { into.add(buf.copyOf(n)) }
            total += n
        }
    }

    /** Stops and gives the recorded samples (empty when nothing was recorded). */
    fun stop(): ShortArray {
        running = false
        try { thread?.join(500) } catch (_: InterruptedException) {}
        thread = null
        val r = record
        record = null
        try { r?.stop() } catch (_: Throwable) {}
        try { r?.release() } catch (_: Throwable) {}
        val mine = chunks
        chunks = ArrayList()
        synchronized(mine) {
            val out = ShortArray(mine.sumOf { it.size })
            var at = 0
            for (c in mine) {
                System.arraycopy(c, 0, out, at, c.size)
                at += c.size
            }
            return out
        }
    }

    companion object {
        private const val TAG = "VoiceSearch"
        const val RATE = 16000
        /** The longest recording: a hold that never ends must not fill the memory. */
        const val MAX_SAMPLES = RATE * 12
        private const val FRAME = RATE / 50
        private const val MARGIN = RATE * 4 / 10

        /**
         * The part of [samples] with speech, with 0.4 s before and after it (a tight cut changes what the model hears).
         * Empty when no part is louder than the room.
         */
        fun trim(samples: ShortArray): ShortArray {
            val frames = samples.size / FRAME
            if (frames < 5) return ShortArray(0)
            val level = DoubleArray(frames)
            for (f in 0 until frames) {
                var sum = 0.0
                for (i in f * FRAME until (f + 1) * FRAME) sum += samples[i].toDouble() * samples[i]
                level[f] = Math.sqrt(sum / FRAME)
            }
            // Louder than the room (4 times its quiet fifth). In a recording that is all speech the quiet fifth is
            // speech too: then a quarter of the loudest part is the limit.
            val sorted = level.sortedArray()
            val threshold = maxOf(MIN_LEVEL, minOf(sorted[frames / 5] * 4, sorted[frames - 1] / 4))
            var first = -1
            var last = -1
            for (f in 0 until frames) {
                if (level[f] > threshold) {
                    if (first < 0) first = f
                    last = f
                }
            }
            if (first < 0) return ShortArray(0)
            val from = maxOf(0, first * FRAME - MARGIN)
            val to = minOf(samples.size, (last + 1) * FRAME + MARGIN)
            return samples.copyOfRange(from, to)
        }

        /** Quiet-room noise on the Y2's microphone is about 5 to 30 (of 32768); speech near it is above 1000. */
        private const val MIN_LEVEL = 150.0

        fun writeWav(file: File, samples: ShortArray) {
            val data = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(samples.size * 2)
            for (s in samples) data.putShort(s)
            RandomAccessFile(file, "rw").use {
                it.setLength(0)
                it.write(data.array())
            }
        }
    }
}
