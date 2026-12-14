package com.themoon.y1.models

import java.io.File

/**
 * The album of each song file of a library and the place of the song in the track order of that album
 * ([AlbumTrackOrder]), for Shuffle Albums. Made one time for an [AlbumIndex] ([of] keeps the last one), so that the
 * shuffle of a long queue makes no album key and compares no title. An album here is one title of one album artist
 * (Group Albums = Title + Artist), also when the index groups by title only: two artists with a "Greatest Hits" are
 * two albums to play. No Android types.
 */
class AlbumPlaces private constructor(private val places: HashMap<String, Place>) {
    private class Place(val album: String, val rank: Int)

    /** The album key of [file]; null when the library does not have the file. */
    fun albumOf(file: File): String? = places[file.absolutePath]?.album

    /** The track order of the files of one album. Files that the library does not have: by name, ignoring case. */
    val order: Comparator<File> = Comparator { a, b ->
        val placeA = places[a.absolutePath]
        val placeB = places[b.absolutePath]
        if (placeA != null && placeB != null) placeA.rank - placeB.rank else a.name.compareTo(b.name, ignoreCase = true)
    }

    companion object {
        private var last: Pair<AlbumIndex, AlbumPlaces>? = null

        /**
         * The places of the songs of [albums]; [trackNumbers]: the track number of each absolute path. The places of
         * the last index are kept: a caller on another thread waits for a build that runs.
         */
        @Synchronized
        fun of(albums: AlbumIndex, trackNumbers: Map<String, Int>): AlbumPlaces {
            last?.let { if (it.first === albums) return it.second }
            var count = 0
            for (songs in albums.songs.values) count += songs.size
            val byArtist: Map<String, List<SongItem>> = if (albums.byArtist) albums.songs else {
                val groups = HashMap<String, MutableList<SongItem>>()
                for (songs in albums.songs.values) {
                    for (song in songs) groups.getOrPut(AlbumKey.of(song, byArtist = true)) { ArrayList(4) }.add(song)
                }
                groups
            }
            val places = HashMap<String, Place>(count * 4 / 3 + 1)
            val order = AlbumTrackOrder.songs(trackNumbers)
            for ((key, songs) in byArtist) {
                var rank = 0
                for (song in songs.sortedWith(order)) places[song.file.absolutePath] = Place(key, rank++)
            }
            return AlbumPlaces(places).also { last = albums to it }
        }
    }
}
