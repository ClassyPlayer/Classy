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
    fun chooseDirPrefersWritableCardAndFallsBackToPrimary() {
        val card = temp.newFolder("card")
        val primary = temp.newFolder("primary")
        val ensure: (File) -> File = { d -> d.apply { mkdirs() } }

        val chosen = ScreenshotFiles.chooseDir(card, primary, ensure)
        assertEquals(File(card, ScreenshotFiles.SUBDIR), chosen)
        assertTrue(chosen.isDirectory)

        val fallbackNull = ScreenshotFiles.chooseDir(null, primary, ensure)
        assertEquals(File(primary, ScreenshotFiles.SUBDIR), fallbackNull)
        assertTrue(fallbackNull.isDirectory)

        // When the card path is a regular file (not a writable directory), fall back to primary
        val brokenCard = temp.newFile("not_a_dir")
        val fallbackBroken = ScreenshotFiles.chooseDir(brokenCard, primary, ensure)
        assertEquals(File(primary, ScreenshotFiles.SUBDIR), fallbackBroken)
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
