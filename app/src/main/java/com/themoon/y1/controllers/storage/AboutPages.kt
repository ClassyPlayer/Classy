package com.themoon.y1.controllers.storage

import java.io.File
import java.util.Locale

/** The storage of the player in bytes, and the part of it that each kind of file uses. */
data class StorageUse(val capacity: Long, val free: Long, val audio: Long = 0, val video: Long = 0, val photos: Long = 0) {
    val used: Long get() = Math.max(0L, capacity - free)

    /** All that is not audio, video or photos: the system, the app data and other files. */
    val other: Long get() = Math.max(0L, used - audio - video - photos)
}

/** The pure parts of the About pages (Settings, About, Library & Storage). No Android dependencies. */
object AboutPages {
    /** The pages, in the order of the iPod classic: capacity, counts, model and version. */
    const val CAPACITY = 0
    const val COUNTS = 1
    const val INFO = 2
    const val COUNT = 3

    /** The centre button: the next page, and the first one after the last. */
    fun next(page: Int): Int = (page + 1) % COUNT

    /** One wheel step: the next page or the page before, with a stop at the two ends. */
    fun stepped(page: Int, delta: Int): Int = (page + Integer.signum(delta)).coerceIn(0, COUNT - 1)

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 MB"
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        if (gb >= 1.0) return String.format(Locale.US, "%.1f GB", gb)
        return "${bytes / (1024 * 1024)} MB"
    }

    /**
     * The widths of the parts of the capacity bar, [width] wide for [capacity] bytes: each part in proportion to its
     * bytes. A part with bytes is at least [minWidth] wide, so that it shows; then the largest part gives the space.
     */
    fun partWidths(bytes: LongArray, capacity: Long, width: Float, minWidth: Float): FloatArray {
        val widths = FloatArray(bytes.size)
        if (capacity <= 0 || width <= 0f) return widths
        for (i in bytes.indices) {
            if (bytes[i] > 0) widths[i] = Math.max(minWidth, (bytes[i].toDouble() / capacity * width).toFloat())
        }
        val over = widths.sum() - width
        if (over > 0f) {
            val largest = widths.indices.maxByOrNull { widths[it] } ?: return widths
            widths[largest] = Math.max(0f, widths[largest] - over)
        }
        return widths
    }

    /** The bytes and the number of the files in folders. */
    data class Measure(val bytes: Long, val files: Int)

    /**
     * The files below [dirs] (a folder that is in the list two times, or below another one of the list, counts one
     * time), at each depth; a folder that is a link is not opened (a link can make a loop). The bytes are those of
     * all files. [counted]: which files [Measure.files] counts, by lower-case extension; as in the media screens, a
     * file that is empty, hidden (the name starts with a dot: macOS writes a "._" file beside each file) or below a
     * hidden folder is not counted.
     */
    fun measure(dirs: List<File>, counted: Set<String> = emptySet()): Measure {
        val roots = dirs.map { canonical(it) ?: it.absoluteFile }.distinct()
        val top = roots.filter { dir -> roots.none { it != dir && dir.path.startsWith(it.path + File.separator) } }
        var bytes = 0L
        var files = 0
        // The folders to read, each with "it is hidden or below a hidden folder". A list, not a recursion: no depth limit
        val pending = ArrayList<Pair<File, Boolean>>()
        for (dir in top) pending.add(dir to false)
        while (pending.isNotEmpty()) {
            val (dir, hidden) = pending.removeAt(pending.size - 1)
            val entries = dir.listFiles() ?: continue
            for (file in entries) {
                val isHidden = hidden || file.name.startsWith(".")
                if (file.isDirectory) {
                    // The path of a folder here has no link before its name: with a link, its canonical path is another one
                    if (canonical(file)?.path == file.path) pending.add(file to isHidden)
                } else {
                    val size = file.length()
                    bytes += size
                    if (!isHidden && size > 0 && file.extension.lowercase(Locale.US) in counted) files++
                }
            }
        }
        return Measure(bytes, files)
    }

    private fun canonical(file: File): File? = try { file.canonicalFile } catch (_: java.io.IOException) { null }

    val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "m4b", "aac", "flac", "ogg", "opus", "wav", "wma", "ape")
    val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "bmp", "webp")
}
