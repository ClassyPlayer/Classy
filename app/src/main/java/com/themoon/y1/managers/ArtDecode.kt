package com.themoon.y1.managers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.themoon.y1.io.ReadBuffers
import java.io.File

/**
 * Decodes covers: the art of Now Playing and of the cover panes, and the thumbnails of [AlbumCoverManager]. From bytes,
 * before Android 5, the bitmap is purgeable: its pixels are in ashmem, not in the Java heap (#135). The Dalvik heap does
 * not move objects, so a new cover in it (128 KB for a thumbnail, 250 KB–1 MB for the art) often found no free block:
 * the heap grew with two blocking GCs (~80 ms each on the Y2). Only decodeByteArray and decodeFileDescriptor make a
 * purgeable bitmap (decodeFile reads a stream).
 */
object ArtDecode {
    /** The thumbnails are 10–35 KB JPEGs. Two buffers: [AlbumCoverManager] reads on at most two threads. */
    private val thumbBuffers = ReadBuffers(64 * 1024, 2)

    /**
     * The first [length] bytes of [data] decoded at 1/[sample] of their size, as [config] when given. The decoder
     * copies the bytes it needs (inInputShareable = false), so the caller can use [data] again. A purgeable bitmap
     * decodes at its first use: [Bitmap.getPixel] decodes it now, on this thread, not at its first draw on the main
     * thread.
     */
    @Suppress("DEPRECATION")
    fun decode(data: ByteArray, sample: Int, length: Int = data.size, config: Bitmap.Config? = null): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (config != null) inPreferredConfig = config
            if (android.os.Build.VERSION.SDK_INT < 21) {
                inPurgeable = true
                inInputShareable = false // a copy of the bytes in native memory: the Java array can go
            }
        }
        val bmp = BitmapFactory.decodeByteArray(data, 0, length, opts) ?: return null
        bmp.getPixel(0, 0)
        return bmp
    }

    /**
     * A thumbnail file (256 × 256 JPEG) decoded as RGB_565. The file is read into a buffer that is used again
     * ([ReadBuffers]): Cover Flow loads one thumbnail for each album it passes, and a new array for each file was a
     * blocking GC for each album of a first pass.
     */
    fun decodeThumb(file: File): Bitmap? =
        thumbBuffers.read(file) { data, length -> decode(data, 1, length, Bitmap.Config.RGB_565) }

    /** [data] decoded with both sides at most [maxSide] (a power-of-2 scale). */
    fun decodeToFit(data: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        return decode(data, ArtSampling.sampleToFit(bounds.outWidth, bounds.outHeight, maxSide))
    }

    /**
     * A cover file decoded with both sides at most [maxSide]. Not purgeable (only a decode from bytes can be), but
     * not larger than needed: a folder cover can be a few thousand pixels.
     */
    fun decodeFileToFit(file: File, maxSide: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        opts.inJustDecodeBounds = false
        opts.inSampleSize = ArtSampling.sampleToFit(opts.outWidth, opts.outHeight, maxSide)
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }
}
