package com.themoon.y1.models

/**
 * The [AlbumIndex] of the music library, kept until the library or Group Albums changes. [prepare] makes it on a
 * background thread after each library load, so that the first Music → Albums of a session is also fast. No Android
 * types.
 */
object AlbumIndexCache {
    private class Entry(val version: Int, val index: AlbumIndex)

    @Volatile
    private var entry: Entry? = null

    /** The background build that runs, and the library version and Group Albums that it is for. */
    private var building: Thread? = null
    private var buildingVersion = -1
    private var buildingByArtist = false

    /**
     * The index of library [version] with Group Albums [byArtist]. While [prepare] makes it, this waits for that build;
     * when there is none, it is made here from [songs].
     */
    fun get(version: Int, byArtist: Boolean, songs: () -> List<SongItem>): AlbumIndex {
        find(version, byArtist)?.let { return it }
        val running = synchronized(this) { building?.takeIf { buildingVersion == version && buildingByArtist == byArtist } }
        if (running != null) {
            try {
                running.join()
            } catch (_: InterruptedException) {}
            find(version, byArtist)?.let { return it }
        }
        return AlbumIndex.of(songs(), byArtist).also { put(version, it) }
    }

    private fun find(version: Int, byArtist: Boolean): AlbumIndex? =
        entry?.takeIf { it.version == version && it.index.byArtist == byArtist }?.index

    /** Keeps [index] of library [version], unless the cache has a newer one. */
    @Synchronized
    fun put(version: Int, index: AlbumIndex) {
        val e = entry
        if (e == null || e.version <= version) entry = Entry(version, index)
    }

    /** Makes the index of library [version] from [snapshot] (a copy of the songs) on a low-priority thread. */
    @Synchronized
    fun prepare(version: Int, snapshot: List<SongItem>, byArtist: Boolean) {
        val t = Thread({ put(version, AlbumIndex.of(snapshot, byArtist)) }, "y1-album-index")
        t.priority = Thread.MIN_PRIORITY
        building = t
        buildingVersion = version
        buildingByArtist = byArtist
        t.start()
    }

    /** Only for tests: forget the kept index. */
    @Synchronized
    internal fun clear() {
        entry = null
        building = null
        buildingVersion = -1
    }
}
