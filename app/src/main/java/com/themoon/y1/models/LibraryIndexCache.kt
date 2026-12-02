package com.themoon.y1.models

/**
 * The [LibraryIndex] of the music library, kept until the library or Group Albums changes. [prepare] makes it on a
 * background thread after each library load, so that the first opening of a Music list is also fast. No Android types.
 */
object LibraryIndexCache {
    private class Entry(val version: Int, val index: LibraryIndex)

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
    fun get(version: Int, byArtist: Boolean, songs: () -> List<SongItem>): LibraryIndex {
        find(version, byArtist)?.let { return it }
        val running = synchronized(this) { building?.takeIf { buildingVersion == version && buildingByArtist == byArtist } }
        if (running != null) {
            // The build runs at low priority so that it does not slow playback; a caller that waits for it (a list that
            // opens) gives it normal priority, so that the wait is not longer than a build here.
            running.priority = Thread.NORM_PRIORITY
            try {
                running.join()
            } catch (_: InterruptedException) {}
            find(version, byArtist)?.let { return it }
        }
        return LibraryIndex.of(songs(), byArtist).also { put(version, it) }
    }

    private fun find(version: Int, byArtist: Boolean): LibraryIndex? =
        entry?.takeIf { it.version == version && it.index.albums.byArtist == byArtist }?.index

    /** Keeps [index] of library [version], unless the cache has a newer one. */
    @Synchronized
    fun put(version: Int, index: LibraryIndex) {
        val e = entry
        if (e == null || e.version <= version) entry = Entry(version, index)
    }

    /**
     * Makes the index of library [version] from [snapshot] (a copy of the songs) on a low-priority thread, then gives it
     * to [onReady] on that thread.
     */
    @Synchronized
    fun prepare(version: Int, snapshot: List<SongItem>, byArtist: Boolean, onReady: (LibraryIndex) -> Unit = {}) {
        val t = Thread({
            val index = LibraryIndex.of(snapshot, byArtist)
            put(version, index)
            onReady(index)
        }, "y1-library-index")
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
