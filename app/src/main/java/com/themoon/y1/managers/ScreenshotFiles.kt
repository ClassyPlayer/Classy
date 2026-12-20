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
 * Pure-Kotlin file selection, PNG validation, and atomic writing for screenshots.
 */
object ScreenshotFiles {

    const val SUBDIR = "Photos/Screenshots"
    private const val PREFIX = "Screenshot_"
    private const val EXT = ".png"
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    /**
     * Picks `<root>/Photos/Screenshots` from the first writable distinct root in [roots]
     * (for example card root first, then distinct internal storage). Falls back to the first root
     * if none are writable.
     */
    fun chooseDir(roots: List<File>, ensureDir: (File) -> File): File {
        require(roots.isNotEmpty()) { "roots must not be empty" }
        val seen = HashSet<String>()
        for (root in roots) {
            val key = try {
                root.canonicalPath
            } catch (_: Exception) {
                root.absolutePath
            }
            if (!seen.add(key)) continue
            val candidate = ensureDir(File(root, SUBDIR))
            val writable = try {
                candidate.isDirectory && candidate.canWrite()
            } catch (_: Exception) {
                false
            }
            if (writable) return candidate
        }
        return ensureDir(File(roots.first(), SUBDIR))
    }

    /** True when [bytes] starts with the 8-byte PNG file signature. */
    fun isPng(bytes: ByteArray): Boolean {
        if (bytes.size < PNG_SIGNATURE.size) return false
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[i] != PNG_SIGNATURE[i]) return false
        }
        return true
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
        val ok = try {
            var written = false
            FileOutputStream(tmp).use { fos ->
                BufferedOutputStream(fos).use { bos ->
                    written = write(bos)
                    if (written) bos.flush()
                }
            }
            written
        } catch (_: Exception) {
            false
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
