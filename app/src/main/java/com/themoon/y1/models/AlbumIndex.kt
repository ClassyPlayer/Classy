package com.themoon.y1.models

/**
 * The albums of a song list, made in one pass over the songs: the first song of each album and the songs of each
 * album, by album key (AlbumKey with Group Albums [byArtist]). Music → Albums, the album lists of an artist or genre
 * and Cover Flow use it. No Android types.
 */
class AlbumIndex private constructor(
    /** The first song of each album, in the order of the songs. */
    val firstSongs: List<SongItem>,
    /** The songs by album key, in the order of the songs. */
    val songs: Map<String, List<SongItem>>,
    /** The Group Albums setting that the keys were made with. */
    val byArtist: Boolean,
) {
    /** The song count of the album [key]; 0 if there is no such album. */
    fun count(key: String): Int = songs[key]?.size ?: 0

    companion object {
        /** The index of [songs], with the keys of Group Albums [byArtist]. */
        fun of(songs: List<SongItem>, byArtist: Boolean): AlbumIndex {
            val firsts = ArrayList<SongItem>()
            val albums = HashMap<String, MutableList<SongItem>>()
            for (song in songs) {
                val key = AlbumKey.of(song, byArtist)
                var list = albums[key]
                if (list == null) {
                    list = ArrayList(4)
                    albums[key] = list
                    firsts.add(song)
                }
                list.add(song)
            }
            return AlbumIndex(firsts, albums, byArtist)
        }
    }
}
