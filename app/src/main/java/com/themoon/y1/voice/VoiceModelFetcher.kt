package com.themoon.y1.voice

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Gets [files] into [dir], each under a temporary name (`.part`), and checks their sizes and SHA-256 checksums.
 * [install] then gives them their names, so a download that stops never looks like a model. [open] gives the content
 * of an address.
 */
class VoiceModelFetcher(
    private val files: List<VoiceModel.ModelFile>,
    private val dir: File,
    private val isCancelled: () -> Boolean = { false },
    private val open: (String) -> InputStream
) {
    class CancelledException : IOException("cancelled")

    /** The server gave a file that is not the file of the release. */
    class WrongFileException(message: String) : IOException(message)

    /** [onProgress] gets the percent of all files together, at each change. An error or a cancel deletes what is there. */
    fun fetch(onProgress: (Int) -> Unit) {
        val total = files.sumOf { it.size }
        var done = 0L
        var shown = -1
        try {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no folder $dir")
            for (file in files) {
                fetchFile(file) { bytes ->
                    done += bytes
                    val percent = (done * 100 / total).toInt()
                    if (percent != shown) {
                        shown = percent
                        onProgress(percent)
                    }
                }
            }
        } catch (t: Throwable) {
            deleteParts()
            throw t
        }
    }

    private fun fetchFile(file: VoiceModel.ModelFile, onBytes: (Int) -> Unit) {
        if (isCancelled()) throw CancelledException()
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        open(file.url).use { input ->
            FileOutputStream(part(file)).use { out ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (isCancelled()) throw CancelledException()
                    size += n
                    if (size > file.size) throw WrongFileException("${file.name}: more than ${file.size} bytes")
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    onBytes(n)
                }
                // On the storage before the file gets its name: the player can lose its power at any time
                out.fd.sync()
            }
        }
        if (size != file.size) throw WrongFileException("${file.name}: $size bytes, not ${file.size}")
        val sha256 = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (sha256 != file.sha256) throw WrongFileException("${file.name}: SHA-256 $sha256")
    }

    /**
     * Gives the files of a finished [fetch] their names. A cancel counts until the first file has its name. After an
     * error, the files that this install added are gone again: Settings cannot remove a part of a model.
     */
    fun install() {
        val added = ArrayList<File>()
        try {
            if (isCancelled()) throw CancelledException()
            for (file in files) {
                val to = File(dir, file.name)
                val isNew = !to.exists()
                if (!part(file).renameTo(to)) throw IOException("no rename to $to")
                if (isNew) added += to
            }
        } catch (t: Throwable) {
            for (file in added) file.delete()
            throw t
        } finally {
            deleteParts()
        }
    }

    private fun deleteParts() {
        for (file in files) part(file).delete()
    }

    private fun part(file: VoiceModel.ModelFile) = File(dir, file.name + ".part")

    private companion object {
        const val BUFFER = 32 * 1024
    }
}
