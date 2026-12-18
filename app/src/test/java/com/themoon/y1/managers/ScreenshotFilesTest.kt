package com.themoon.y1.managers

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class ScreenshotFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun nextFileFormatsTimestampAndAvoidsCollisions() {
        val dir = temp.newFolder("shots")
        val utc = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 17, 19, 15, 30)
            set(Calendar.MILLISECOND, 0)
        }
        val ts = cal.timeInMillis

        val first = ScreenshotFiles.nextFile(dir, ts, utc)
        assertEquals("Screenshot_20261217_191530.png", first.name)

        first.writeBytes(byteArrayOf(1))
        val second = ScreenshotFiles.nextFile(dir, ts, utc)
        assertEquals("Screenshot_20261217_191530_1.png", second.name)

        second.writeBytes(byteArrayOf(2))
        val third = ScreenshotFiles.nextFile(dir, ts, utc)
        assertEquals("Screenshot_20261217_191530_2.png", third.name)
    }

    @Test
    fun chooseDirPrefersWritableCardAndFallsBackToDistinctStorage() {
        val card = temp.newFolder("card")
        val primary = temp.newFolder("primary")
        val secondary = temp.newFolder("secondary")
        val ensure: (File) -> File = { d -> d.apply { mkdirs() } }

        // Y2 layout: card (sdcard1) preferred over internal (sdcard0)
        val chosen = ScreenshotFiles.chooseDir(listOf(card, primary, card), ensure)
        assertEquals(File(card, ScreenshotFiles.SUBDIR), chosen)
        assertTrue(chosen.isDirectory)

        // When card is unwritable (regular file), fall back to primary
        val brokenCard = temp.newFile("not_a_dir")
        val fallbackPrimary = ScreenshotFiles.chooseDir(listOf(brokenCard, primary), ensure)
        assertEquals(File(primary, ScreenshotFiles.SUBDIR), fallbackPrimary)
        assertTrue(fallbackPrimary.isDirectory)

        // Y1 layout: card and primary alias sdcard0; if Photos is a regular file on sdcard0, fall back to sdcard1
        val y1Card = temp.newFolder("y1_sdcard0")
        File(y1Card, "Photos").writeText("not a directory")
        val fallbackY1Internal = ScreenshotFiles.chooseDir(listOf(y1Card, y1Card, secondary), ensure)
        assertEquals(File(secondary, ScreenshotFiles.SUBDIR), fallbackY1Internal)
        assertTrue(fallbackY1Internal.isDirectory)
    }

    @Test
    fun isPngValidatesHeaderSignature() {
        assertTrue(
            ScreenshotFiles.isPng(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
            )
        )
        assertFalse(ScreenshotFiles.isPng(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        assertFalse(ScreenshotFiles.isPng("not a png".toByteArray()))
        assertFalse(ScreenshotFiles.isPng(ByteArray(0)))
    }

    @Test
    fun writeAtomicRenamesOnSuccessAndCleansUpTempOnFailure() {
        val dir = temp.newFolder("atomic")
        val target = File(dir, "Screenshot_20261217_191530.png")
        val payload = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)

        val ok = ScreenshotFiles.writeAtomic(target) { out ->
            out.write(payload)
            true
        }
        assertTrue(ok)
        assertTrue(target.isFile)
        assertArrayEquals(payload, target.readBytes())
        assertFalse(ScreenshotFiles.tempFile(target).exists())

        val failedTarget = File(dir, "Screenshot_20261217_191531.png")
        val failed = ScreenshotFiles.writeAtomic(failedTarget) { out ->
            out.write(byteArrayOf(1, 2, 3))
            false
        }
        assertFalse(failed)
        assertFalse(failedTarget.exists())
        assertFalse(ScreenshotFiles.tempFile(failedTarget).exists())

        val threwTarget = File(dir, "Screenshot_20261217_191532.png")
        val threw = ScreenshotFiles.writeAtomic(threwTarget) {
            throw IllegalStateException("disk full")
        }
        assertFalse(threw)
        assertFalse(threwTarget.exists())
        assertFalse(ScreenshotFiles.tempFile(threwTarget).exists())
    }
}
