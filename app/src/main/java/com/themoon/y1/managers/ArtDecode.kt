package com.themoon.y1.managers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Decodes the cover of Now Playing and of the cover panes. From bytes, before Android 5, the bitmap is purgeable: its
 * pixels are in ashmem, not in the Java heap (as [AlbumCoverManager] does for the thumbnails, #135). The Dalvik heap does
 * not move objects, so a new 250 KB–1 MB cover in it often found no free block: the heap grew with two blocking GCs
 * (~80 ms each on the Y2) at each track change. Same size and same pixels as before.
 */
object ArtDecode {
    /**
     * [data] decoded at 1/[sample] of its size. A purgeable bitmap decodes at its first use: [Bitmap.getPixel] decodes
     * it now, on this thread, not at its first draw on the main thread.
     */
    @Suppress("DEPRECATION")
    fun decode(data: ByteArray, sample: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (android.os.Build.VERSION.SDK_INT < 21) {
                inPurgeable = true
                inInputShareable = false // a copy of the bytes in native memory: the Java array can go
            }
        }
        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, opts) ?: return null
        bmp.getPixel(0, 0)
        return bmp
    }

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
