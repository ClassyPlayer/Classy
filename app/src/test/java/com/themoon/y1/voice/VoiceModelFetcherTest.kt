package com.themoon.y1.voice

import com.themoon.y1.managers.UpdateSignature
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPOutputStream

class VoiceModelFetcherTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val one = ByteArray(100_000) { it.toByte() }
    private val two = ByteArray(300_000) { (it * 7).toByte() }
    private val files = listOf(modelFile("one.bin", one), modelFile("two.bin", two))
    private lateinit var dir: File

    private fun modelFile(name: String, content: ByteArray) =
        VoiceModel.ModelFile(name, content.size.toLong(), UpdateSignature.sha256Hex(content), "https://example.org/$name")

    @Before
    fun setUp() {
        dir = File(tmp.root, "voice")
    }

    private fun fetcher(cancelled: () -> Boolean = { false }, server: (String) -> InputStream) =
        VoiceModelFetcher(files, dir, cancelled, server)

    private fun server(first: ByteArray = one, second: ByteArray = two): (String) -> InputStream =
        { url -> (if (url.endsWith("/one.bin")) first else second).inputStream() }

    private fun names(): List<String> = dir.list().orEmpty().sorted()

    @Test
    fun theFilesGetTheirNamesOnlyAtTheInstall() {
        val fetcher = fetcher(server = server())
        fetcher.fetch {}
        assertEquals(listOf("one.bin.part", "two.bin.part"), names())
        fetcher.install()
        assertEquals(listOf("one.bin", "two.bin"), names())
        assertArrayEquals(one, File(dir, "one.bin").readBytes())
        assertArrayEquals(two, File(dir, "two.bin").readBytes())
    }

    @Test
    fun theProgressRisesTo100OverAllFiles() {
        val seen = ArrayList<Int>()
        fetcher(server = server()).fetch { seen += it }
        assertEquals(100, seen.last())
        assertEquals(seen.distinct().sorted(), seen)
    }

    @Test
    fun aFileWithOtherContentIsRefused() {
        val changed = two.copyOf().also { it[5] = 99 }
        assertThrows(VoiceModelFetcher.WrongFileException::class.java) { fetcher(server = server(second = changed)).fetch {} }
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun aShortOrLongFileIsRefused() {
        for (wrong in listOf(two.copyOf(two.size - 1), two.copyOf(two.size + 1), ByteArray(0))) {
            assertThrows(VoiceModelFetcher.WrongFileException::class.java) { fetcher(server = server(second = wrong)).fetch {} }
            assertEquals(emptyList<String>(), names())
        }
    }

    @Test
    fun anErrorInTheSecondFileLeavesNoPart() {
        assertThrows(IOException::class.java) {
            fetcher { url -> if (url.endsWith("/one.bin")) one.inputStream() else throw IOException("HTTP 503") }.fetch {}
        }
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun aCancelStopsAndLeavesNoPart() {
        var cancelled = false
        assertThrows(VoiceModelFetcher.CancelledException::class.java) {
            fetcher({ cancelled }, server()).fetch { if (it >= 50) cancelled = true }
        }
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun aCancelAfterTheLastByteStopsTheInstall() {
        var cancelled = false
        val fetcher = fetcher({ cancelled }, server())
        fetcher.fetch {}
        cancelled = true
        assertThrows(VoiceModelFetcher.CancelledException::class.java) { fetcher.install() }
        assertEquals(emptyList<String>(), names())
    }

    /** A folder with the name of the second file makes its rename fail. */
    private fun blockTheSecondFile() {
        File(dir, "two.bin").mkdirs()
        File(dir, "two.bin/x").writeText("x")
    }

    @Test
    fun aFailedInstallRemovesTheFilesThatItAdded() {
        blockTheSecondFile()
        val fetcher = fetcher(server = server())
        fetcher.fetch {}
        assertThrows(IOException::class.java) { fetcher.install() }
        assertEquals(listOf("two.bin"), names())
    }

    @Test
    fun aFailedInstallDoesNotRemoveAFileThatWasThere() {
        blockTheSecondFile()
        File(dir, "one.bin").writeBytes(one)
        val fetcher = fetcher(server = server())
        fetcher.fetch {}
        assertThrows(IOException::class.java) { fetcher.install() }
        assertEquals(listOf("one.bin", "two.bin"), names())
        assertArrayEquals(one, File(dir, "one.bin").readBytes())
    }

    /** A failed download does not touch a model that is there. */
    @Test
    fun aFailedDownloadKeepsTheInstalledFiles() {
        dir.mkdirs()
        File(dir, "one.bin").writeText("old")
        assertThrows(IOException::class.java) { fetcher { throw IOException("no network") }.fetch {} }
        assertEquals("old", File(dir, "one.bin").readText())
    }

    /** A dictionary comes packed: the size and the checksum are of the packed file. */
    @Test
    fun aPackedFileIsUnpacked() {
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(two) } }.toByteArray()
        fun fetcher(content: ByteArray) = VoiceModelFetcher(
            listOf(VoiceModel.ModelFile("two.tsv", packed.size.toLong(), UpdateSignature.sha256Hex(packed), "https://example.org/two.tsv.gz", gzip = true)), dir
        ) { content.inputStream() }
        val seen = ArrayList<Int>()
        fetcher(packed).apply { fetch { seen += it }; install() }
        assertEquals(listOf("two.tsv"), names())
        assertArrayEquals(two, File(dir, "two.tsv").readBytes())
        assertEquals(100, seen.last())
        for (wrong in listOf(packed.copyOf(packed.size - 9), packed + 1, two, packed.copyOf().also { it[4] = 7 })) {
            assertThrows(VoiceModelFetcher.WrongFileException::class.java) { fetcher(wrong).fetch {} }
            assertEquals(listOf("two.tsv"), names())
        }
    }
}
