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
}
