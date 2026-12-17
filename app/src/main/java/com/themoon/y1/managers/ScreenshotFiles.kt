package com.themoon.y1.managers

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-Kotlin file selection and atomic PNG writing for screenshots.
 */
object ScreenshotFiles {

    const val SUBDIR = "Photos/Screenshots"
    private const val PREFIX = "Screenshot_"
    private const val EXT = ".png"

    /**
     * Picks `<cardRoot>/Photos/Screenshots` when [cardRoot] is present and writable,
     * falling back to `<primaryRoot>/Photos/Screenshots`.
     */
    fun chooseDir(cardRoot: File?, primaryRoot: File, ensureDir: (File) -> File): File {
        if (cardRoot != null) {
            val onCard = ensureDir(File(cardRoot, SUBDIR))
            val writable = try {
                onCard.isDirectory && onCard.canWrite()
            } catch (_: Exception) {
                false
            }
            if (writable) return onCard
        }
        return ensureDir(File(primaryRoot, SUBDIR))
    }

    /**
     * Builds a unique PNG file inside [dir] named `Screenshot_yyyyMMdd_HHmmss.png`,
     * appending `_1`, `_2`, ... if a file with that name already exists.
     */
    fun nextFile(dir: File, timeMs: Long, timeZone: TimeZone = TimeZone.getDefault()): File {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply {
            this.timeZone = timeZone
        }
        val base = "$PREFIX${fmt.format(Date(timeMs))}"
        var candidate = File(dir, "$base$EXT")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_${suffix}$EXT")
            suffix++
        }
        return candidate
    }

    /** Hidden temporary sibling file used by [writeAtomic]. */
    fun tempFile(target: File): File = File(target.parentFile, ".${target.name}.tmp")

    /**
     * Writes to a hidden temporary file and renames it to [target] on success.
     * Deletes the temporary file on any failure so partial PNGs are never left behind.
     */
    fun writeAtomic(target: File, write: (OutputStream) -> Boolean): Boolean {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            try {
                parent.mkdirs()
            } catch (_: Exception) {
                return false
            }
        }
        val tmp = tempFile(target)
        var ok = false
        try {
            FileOutputStream(tmp).use { fos ->
                BufferedOutputStream(fos).use { bos ->
                    ok = write(bos)
                    if (ok) bos.flush()
                }
            }
        } catch (_: Exception) {
            ok = false
        }
        if (!ok) {
            tmp.delete()
            return false
        }
        if (tmp.renameTo(target)) return true
        tmp.delete()
        return false
    }
}
