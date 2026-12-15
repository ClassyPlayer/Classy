package com.themoon.y1.controllers.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AboutPagesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val gb = 1024L * 1024 * 1024

    @Test
    fun theCentreButtonGoesThroughThePagesAndStartsAgain() {
        assertEquals(AboutPages.COUNTS, AboutPages.next(AboutPages.CAPACITY))
        assertEquals(AboutPages.INFO, AboutPages.next(AboutPages.COUNTS))
        assertEquals(AboutPages.CAPACITY, AboutPages.next(AboutPages.INFO))
    }

    @Test
    fun theWheelStopsAtTheFirstAndTheLastPage() {
        assertEquals(AboutPages.COUNTS, AboutPages.stepped(AboutPages.CAPACITY, 1))
        assertEquals(AboutPages.CAPACITY, AboutPages.stepped(AboutPages.CAPACITY, -1))
        assertEquals(AboutPages.INFO, AboutPages.stepped(AboutPages.INFO, 3))
        assertEquals(AboutPages.COUNTS, AboutPages.stepped(AboutPages.INFO, -2))
    }

    @Test
    fun otherIsTheUsedSpaceThatNoKindOfFileExplains() {
        val use = StorageUse(capacity = 100 * gb, free = 40 * gb, audio = 30 * gb, video = 10 * gb, photos = 5 * gb)

        assertEquals(60 * gb, use.used)
        assertEquals(15 * gb, use.other)
        // Files counted two times (a folder in two kinds) do not make it negative
        assertEquals(0L, use.copy(audio = 70 * gb).other)
    }

    @Test
    fun sizesShowInGbWithOneDecimalOrInMb() {
        assertEquals("15.3 GB", AboutPages.formatSize((15.3 * gb).toLong()))
        assertEquals("512 MB", AboutPages.formatSize(gb / 2))
        assertEquals("0 MB", AboutPages.formatSize(0))
    }

    @Test
    fun thePartsOfTheBarAreInProportionToTheirBytes() {
        val widths = AboutPages.partWidths(longArrayOf(50 * gb, 0, 25 * gb, 10 * gb), 100 * gb, 400f, 4f)

        assertArrayEquals(floatArrayOf(200f, 0f, 100f, 40f), widths, 0.01f)
    }

    @Test
    fun aSmallPartStillShowsAndTheLargestPartGivesTheSpace() {
        val widths = AboutPages.partWidths(longArrayOf(99 * gb, gb / 1000, gb), 100 * gb, 400f, 4f)

        // 396 + 4 + 4 = 404: the audio part gives 4
        assertArrayEquals(floatArrayOf(392f, 4f, 4f), widths, 0.01f)
    }

    @Test
    fun measureAddsTheFilesOfAllFoldersBelowAndCountsTheWantedOnes() {
        val music = folder.newFolder("Music")
        val album = File(music, "Artist/Album").apply { mkdirs() }
        File(album, "01.mp3").writeBytes(ByteArray(300))
        File(album, "02.FLAC").writeBytes(ByteArray(500))
        File(album, "cover.jpg").writeBytes(ByteArray(40))

        val measure = AboutPages.measure(listOf(music), AboutPages.AUDIO_EXTENSIONS)

        assertEquals(AboutPages.Measure(840L, 2), measure)
    }

    @Test
    fun aFolderInTheListTwoTimesOrBelowAnotherCountsOneTime() {
        val music = folder.newFolder("Music")
        val podcasts = File(music, "Podcasts").apply { mkdirs() }
        File(music, "a.mp3").writeBytes(ByteArray(100))
        File(podcasts, "b.mp3").writeBytes(ByteArray(10))

        val measure = AboutPages.measure(listOf(music, podcasts, File(music.path), File(folder.root, "none")), AboutPages.AUDIO_EXTENSIONS)

        assertEquals(AboutPages.Measure(110L, 2), measure)
    }

    @Test
    fun aFileManyFoldersDeepIsMeasured() {
        val music = folder.newFolder("Music")
        val deep = File(music, (1..20).joinToString("/") { "d$it" }).apply { mkdirs() }
        File(deep, "a.mp3").writeBytes(ByteArray(100))

        assertEquals(AboutPages.Measure(100L, 1), AboutPages.measure(listOf(music), AboutPages.AUDIO_EXTENSIONS))
    }

    @Test
    fun aFolderThatIsALinkIsNotOpened() {
        val music = folder.newFolder("Music")
        File(music, "a.mp3").writeBytes(ByteArray(100))
        try {
            // A loop: Music/loop is Music
            java.nio.file.Files.createSymbolicLink(File(music, "loop").toPath(), music.toPath())
        } catch (e: Exception) {
            org.junit.Assume.assumeNoException(e)
        }

        assertEquals(AboutPages.Measure(100L, 1), AboutPages.measure(listOf(music), AboutPages.AUDIO_EXTENSIONS))
    }

    @Test
    fun hiddenAndEmptyFilesGiveBytesButAreNotCounted() {
        val photos = folder.newFolder("Photos")
        File(photos, "IMG_0001.jpg").writeBytes(ByteArray(300))
        File(photos, "._IMG_0001.jpg").writeBytes(ByteArray(40))
        File(photos, "empty.jpg").writeBytes(ByteArray(0))
        val hidden = File(photos, ".trash/2026").apply { mkdirs() }
        File(hidden, "old.jpg").writeBytes(ByteArray(200))

        val measure = AboutPages.measure(listOf(photos), AboutPages.PHOTO_EXTENSIONS)

        assertEquals(AboutPages.Measure(540L, 1), measure)
    }
}
