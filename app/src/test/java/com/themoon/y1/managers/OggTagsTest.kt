package com.themoon.y1.managers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/** The tags of Ogg Vorbis and Opus files: the readers stop after the comment packet of the stream with the tags. */
class OggTagsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val reader get() = AudioPlayerManager.getInstance()

    private val comments = listOf("TITLE=Song", "ARTIST=Band", "ALBUM=Record", "TRACKNUMBER=7")

    private fun le(value: Long, bytes: Int): ByteArray = ByteArray(bytes) { (value ushr (8 * it)).toByte() }

    /** One logical stream: [pages] gives the Ogg pages of some packets, with at most 255 lacing values in a page. */
    private class Stream(val serial: Int) {
        private var seq = 0
        private var started = false

        fun pages(vararg packets: ByteArray, granule: Long = 0L): ByteArray {
            val out = ByteArrayOutputStream()
            val table = ArrayList<Int>()
            val body = ByteArrayOutputStream()
            var continued = false
            fun flush(packetGoesOn: Boolean) {
                val type = (if (continued) 1 else 0) or (if (!started) 2 else 0)
                started = true
                out.write("OggS".toByteArray())
                out.write(0)
                out.write(type)
                for (i in 0 until 8) out.write((granule ushr (8 * i)).toInt())
                for (i in 0 until 4) out.write(serial ushr (8 * i))
                for (i in 0 until 4) out.write(seq ushr (8 * i))
                out.write(ByteArray(4))
                out.write(table.size)
                for (s in table) out.write(s)
                out.write(body.toByteArray())
                seq++
                table.clear()
                body.reset()
                continued = packetGoesOn
            }
            for (packet in packets) {
                var at = 0
                while (true) {
                    // A full page in the middle of a packet: the packet goes on in the next page
                    if (table.size == 255) flush(packetGoesOn = true)
                    val segment = minOf(packet.size - at, 255)
                    table.add(segment)
                    body.write(packet, at, segment)
                    at += segment
                    if (segment < 255) break
                }
            }
            if (table.isNotEmpty()) flush(packetGoesOn = false)
            return out.toByteArray()
        }
    }

    private fun commentPacket(magic: ByteArray, comments: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(magic)
        out.write(le(3L, 4))
        out.write("lib".toByteArray())
        out.write(le(comments.size.toLong(), 4))
        for (comment in comments) {
            val bytes = comment.toByteArray()
            out.write(le(bytes.size.toLong(), 4))
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun vorbisId(rate: Int = 44_100): ByteArray =
        byteArrayOf(1) + "vorbis".toByteArray() + le(0L, 4) + byteArrayOf(2) + le(rate.toLong(), 4) + ByteArray(14)

    private fun vorbisComments(comments: List<String>): ByteArray =
        commentPacket(byteArrayOf(3) + "vorbis".toByteArray(), comments) + byteArrayOf(1)

    private fun vorbisSetup(): ByteArray = byteArrayOf(5) + "vorbis".toByteArray() + ByteArray(4_000)

    private fun opusHead(preSkip: Int = 312): ByteArray =
        "OpusHead".toByteArray() + byteArrayOf(1, 2) + le(preSkip.toLong(), 2) + le(48_000L, 4) + ByteArray(3)

    private fun opusTags(comments: List<String>): ByteArray = commentPacket("OpusTags".toByteArray(), comments)

    /** Comments with a filler, so that a comment packet with [magicSize] bytes of magic is [size] bytes; the title is last. */
    private fun filled(size: Int, magicSize: Int, framing: Int): List<String> {
        val rest = comments.drop(1)
        val fixed = magicSize + 4 + 3 + 4 + rest.sumOf { 4 + it.length } + (4 + "X=".length) + (4 + comments[0].length) + framing
        return rest + ("X=" + "p".repeat(size - fixed)) + comments[0]
    }

    private fun file(name: String, vararg parts: ByteArray): File {
        val file = tmp.newFile(name)
        file.outputStream().use { out -> for (part in parts) out.write(part) }
        return file
    }

    private fun assertTags(tags: Array<Any?>) {
        assertEquals("Song", tags[0])
        assertEquals("Band", tags[1])
        assertEquals("Record", tags[2])
        assertEquals("7", tags[6])
    }

    @Test
    fun vorbisTagsAndLength_areRead() {
        val s = Stream(0x1234)
        val ogg = file(
            "a.ogg", s.pages(vorbisId()), s.pages(vorbisComments(comments), vorbisSetup()),
            s.pages(ByteArray(1_500), ByteArray(900)), s.pages(ByteArray(700), granule = 441_000L),
        )
        val tags = reader.extractOggVorbisMetadata(ogg, false)
        assertTags(tags)
        assertEquals(10_000L, tags[11])
    }

    @Test
    fun opusTagsAndLength_areRead_alsoInAnOggFile() {
        val s = Stream(99)
        val bytes = s.pages(opusHead()) + s.pages(opusTags(comments)) + s.pages(ByteArray(400), ByteArray(400)) +
            s.pages(ByteArray(300), granule = 312L + 48_000L * 5)
        val opus = reader.extractOpusMetadata(file("a.opus", bytes), false)
        assertTags(opus)
        assertEquals(5_000L, opus[11])
        // Opus in a .ogg file: the Vorbis reader gives it to the Opus reader
        val ogg = reader.extractOggVorbisMetadata(file("opus.ogg", bytes), false)
        assertTags(ogg)
        assertEquals(5_000L, ogg[11])
    }

    @Test
    fun commentPacketThatGoesOnInTheNextPage_isReadWhole() {
        // 255 lacing values of 255 fill one page: the title is in the second page of the packet
        val v = Stream(1)
        val vorbis = file(
            "a.ogg", v.pages(vorbisId()), v.pages(vorbisComments(filled(255 * 255 + 500, 7, 1)), vorbisSetup()),
            v.pages(ByteArray(700)),
        )
        assertTags(reader.extractOggVorbisMetadata(vorbis, false))
        val o = Stream(2)
        val opus = file("a.opus", o.pages(opusHead()), o.pages(opusTags(filled(255 * 255 + 500, 8, 0))), o.pages(ByteArray(400)))
        assertTags(reader.extractOpusMetadata(opus, false))
    }

    @Test
    fun commentPacketThatEndsAtAPageEnd_isReadWhole() {
        // The packet is 255 * 255 bytes: its last lacing value (0) is the first one of the next page
        val v = Stream(1)
        val vorbis = file(
            "a.ogg", v.pages(vorbisId()), v.pages(vorbisComments(filled(255 * 255, 7, 1)), vorbisSetup()),
            v.pages(ByteArray(700)),
        )
        assertTags(reader.extractOggVorbisMetadata(vorbis, false))
        val o = Stream(2)
        val opus = file("a.opus", o.pages(opusHead()), o.pages(opusTags(filled(255 * 255, 8, 0))), o.pages(ByteArray(400)))
        assertTags(reader.extractOpusMetadata(opus, false))
    }

    @Test
    fun largeCommentPacket_isReadWhole() {
        // The size of a comment packet with an embedded picture: 600 KB in 10 pages, the title after it
        val v = Stream(1)
        val vorbis = file(
            "a.ogg", v.pages(vorbisId()), v.pages(vorbisComments(filled(600_000, 7, 1)), vorbisSetup()),
            v.pages(ByteArray(700)),
        )
        assertTags(reader.extractOggVorbisMetadata(vorbis, false))
        val o = Stream(2)
        val opus = file("a.opus", o.pages(opusHead()), o.pages(opusTags(filled(600_000, 8, 0))), o.pages(ByteArray(400)))
        assertTags(reader.extractOpusMetadata(opus, false))
    }

    @Test
    fun vorbisTags_areRead_whenPagesOfOtherStreamsComeFirst() {
        // 2 streams: the header pages of the other stream are before the Vorbis comments
        var v = Stream(1)
        var other = Stream(2)
        val two = file(
            "two.ogg", v.pages(vorbisId()), other.pages(ByteArray(40)), other.pages(ByteArray(60)), other.pages(ByteArray(3_000)),
            v.pages(vorbisComments(comments), vorbisSetup()), v.pages(ByteArray(700)),
        )
        assertTags(reader.extractOggVorbisMetadata(two, false))

        // 3 streams: 3 first pages, then the Vorbis comments
        v = Stream(1)
        other = Stream(2)
        val third = Stream(3)
        val three = file(
            "three.ogg", v.pages(vorbisId()), other.pages(opusHead()), third.pages(ByteArray(51)),
            v.pages(vorbisComments(comments), vorbisSetup()), other.pages(opusTags(listOf("TITLE=Other"))),
            third.pages(ByteArray(117)), v.pages(ByteArray(700)),
        )
        assertTags(reader.extractOggVorbisMetadata(three, false))

        // The Vorbis stream is not the first stream of the file
        v = Stream(1)
        other = Stream(2)
        val second = file(
            "second.ogg", other.pages(ByteArray(64)), v.pages(vorbisId()), other.pages(ByteArray(88)), other.pages(ByteArray(88)),
            v.pages(vorbisComments(comments), vorbisSetup()), v.pages(ByteArray(700)),
        )
        assertTags(reader.extractOggVorbisMetadata(second, false))
    }

    @Test
    fun opusTags_areRead_whenPagesOfOtherStreamsComeFirst() {
        val o = Stream(1)
        val other = Stream(2)
        val third = Stream(3)
        val opus = file(
            "three.opus", o.pages(opusHead()), other.pages(ByteArray(40)), third.pages(ByteArray(51)),
            other.pages(ByteArray(60)), third.pages(ByteArray(117)), o.pages(opusTags(comments)), o.pages(ByteArray(400)),
        )
        assertTags(reader.extractOpusMetadata(opus, false))
    }

    @Test
    fun fileWithoutAVorbisOrOpusStream_hasNoTags() {
        val s = Stream(1)
        val bytes = s.pages(ByteArray(51)) + s.pages(ByteArray(117)) + s.pages(ByteArray(2_000))
        assertNull(reader.extractOggVorbisMetadata(file("flac.ogg", bytes), false)[0])
        assertNull(reader.extractOpusMetadata(file("flac.opus", bytes), false)[0])
    }
}
