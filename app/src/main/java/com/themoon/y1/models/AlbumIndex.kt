package com.themoon.y1.models

import java.io.File

/**
 * The albums of the whole music library, made in one pass over the songs: the first song of each album and the song
 * count and files of each album, by album key (AlbumKey with Group Albums [byArtist]). Music → Albums made this in two
 * passes over all songs each time it opened (BrowserController and CategoryListAdapter: 0.7–1.0 s with 5,000 songs on
 * a Y2). No Android types.
 */
class AlbumIndex private constructor(
    /** The first song of each album, in the order of the songs. */
    val firstSongs: List<SongItem>,
    /** Song count by album key. */
    val counts: Map<String, Int>,
    /** The files by album key, in the order of the songs. */
    val files: Map<String, List<File>>,
    /** The Group Albums setting that the keys were made with. */
    val byArtist: Boolean,
) {
    companion object {
        /** The index of [songs], with the keys of Group Albums [byArtist]. */
        fun of(songs: List<SongItem>, byArtist: Boolean): AlbumIndex {
            val firsts = ArrayList<SongItem>()
            val counts = HashMap<String, Int>()
            val files = HashMap<String, MutableList<File>>()
            for (song in songs) {
                val key = AlbumKey.of(song, byArtist)
                val count = counts[key]
                if (count == null) firsts.add(song)
                counts[key] = (count ?: 0) + 1
                files.getOrPut(key) { ArrayList() }.add(song.file)
            }
            return AlbumIndex(firsts, counts, files, byArtist)
        }
    }
}
