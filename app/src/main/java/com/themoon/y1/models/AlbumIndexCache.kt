package com.themoon.y1.models

/**
 * The [AlbumIndex] of the music library, kept until the library or Group Albums changes. [prepare] makes it on a
 * background thread after each library load, so that the first Music → Albums of a session is also fast.
 */
object AlbumIndexCache {
    private class Entry(val version: Int, val index: AlbumIndex)

    @Volatile
    private var entry: Entry? = null

    /** The index of library [version] (with Group Albums now); made from [songs] here when there is none yet. */
    fun get(version: Int, songs: () -> List<SongItem>): AlbumIndex {
        entry?.let { if (it.version == version && it.index.byArtist == AlbumKey.byArtist) return it.index }
        return AlbumIndex.of(songs()).also { put(version, it) }
    }

    /** Keeps [index] of library [version], unless the cache has a newer one. */
    @Synchronized
    fun put(version: Int, index: AlbumIndex) {
        val e = entry
        if (e == null || e.version <= version) entry = Entry(version, index)
    }

    /** Makes the index of library [version] from [snapshot] (a copy) on a low-priority thread. */
    fun prepare(version: Int, snapshot: List<SongItem>) {
        Thread({ put(version, AlbumIndex.of(snapshot)) }, "y1-album-index").apply { priority = Thread.MIN_PRIORITY }.start()
    }
}
