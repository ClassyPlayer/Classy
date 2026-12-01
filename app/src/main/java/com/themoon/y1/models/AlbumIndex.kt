package com.themoon.y1.models

import java.io.File

/**
 * The albums of the whole music library, made in one pass over the songs: the first song of each album (AlbumKey, as
 * Group Albums tells), and the song count, the files and the artist of each album. Music → Albums made this in two
 * passes over all songs each time it opened (BrowserController and CategoryListAdapter: 0.7–0.8 s with 5,000 songs on
 * a Y2). No Android types.
 */
class AlbumIndex private constructor(
    /** The first song of each album, in the order of the songs. */
    val firstSongs: List<SongItem>,
    /** Song count by album title and by album key (one map, as CategoryListAdapter reads it: the key first). */
    val counts: Map<String, Int>,
    /** The files by album title and by album key (one map, as [counts]). */
    val files: Map<String, List<File>>,
    /** By album title: the album artist (else the artist) of its first song that has one. */
    val artists: Map<String, String>,
    /** The Group Albums setting ([AlbumKey.byArtist]) that the keys were made with. */
    val byArtist: Boolean,
) {
    companion object {
        /** The index of [songs], with the keys of Group Albums now ([AlbumKey.byArtist]). */
        fun of(songs: List<SongItem>): AlbumIndex {
            val byArtist = AlbumKey.byArtist
            val seen = HashSet<String>()
            val firsts = ArrayList<SongItem>()
            val counts = HashMap<String, Int>()
            val files = HashMap<String, MutableList<File>>()
            val artists = HashMap<String, String>()
            for (song in songs) {
                val key = AlbumKey.of(song)
                if (seen.add(key)) firsts.add(song)
                counts[song.album] = (counts[song.album] ?: 0) + 1
                files.getOrPut(song.album) { ArrayList() }.add(song.file)
                counts[key] = (counts[key] ?: 0) + 1
                files.getOrPut(key) { ArrayList() }.add(song.file)
                val artist = if (song.albumArtist.isNotBlank()) song.albumArtist else song.artist
                if (artist.isNotBlank() && !artists.containsKey(song.album)) artists[song.album] = artist
            }
            return AlbumIndex(firsts, counts, files, artists, byArtist)
        }
    }
}
