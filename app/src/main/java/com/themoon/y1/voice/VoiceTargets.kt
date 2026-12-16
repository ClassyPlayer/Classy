package com.themoon.y1.voice

import com.themoon.y1.models.AlbumKey
import com.themoon.y1.models.SongItem
import com.themoon.y1.voice.VoiceMatcher.Item
import com.themoon.y1.voice.VoiceMatcher.Kind
import java.io.File

/** A result of Voice Search that is not a song or an artist: its name, and the [files] that it plays or opens. */
class VoiceTarget(val item: Item, val files: List<File>)

/** Makes the [VoiceTarget]s of the library lists. */
object VoiceTargets {

    /**
     * The albums of [songs], each with its songs in [order]. Of two editions with one name by one artist ("Album" and
     * "Album (2024 Remaster)") only the one with the shorter name is kept, because their names sound the same.
     * [songsToo]: songs are also searched, so a single that has the name of its one song is left out.
     */
    fun albums(songs: List<SongItem>, byArtist: Boolean, order: Comparator<SongItem>, songsToo: Boolean): List<VoiceTarget> {
        // Each key is read one time: a scan that runs can change the album of a song
        val albums = songs.filter(::hasAlbum).groupBy { AlbumKey.of(it, byArtist) }
        val kept = LinkedHashMap<Pair<String, String>, VoiceTarget>()
        for (tracks in albums.values) {
            val first = tracks.first()
            val name = VoiceMatcher.normalize(first.album, allScripts = true)
            if (songsToo && tracks.size == 1 && name == VoiceMatcher.normalize(first.title, allScripts = true)) continue
            val by = AlbumKey.artistOf(first)
            val target = VoiceTarget(Item(Kind.ALBUM, first.album, by, "$by – ${first.album}"), tracks.sortedWith(order).map { it.file })
            // An album with no text to compare is only equal to itself
            val key = name.ifEmpty { first.album } to VoiceMatcher.normalize(by, allScripts = true)
            val other = kept[key]
            if (other == null || first.album.length < other.item.name.length) kept[key] = target
        }
        return kept.values.toList()
    }

    /**
     * The positions in [songs] that play with the song [track]: its album in [order], as the album screen shows it, or
     * with [inAlbum] false the songs of its artist. A song with no album plays with its artist.
     */
    fun songQueue(songs: List<SongItem>, track: Int, inAlbum: Boolean, byArtist: Boolean, order: Comparator<SongItem>): List<Int> {
        val song = songs[track]
        if (!inAlbum || !hasAlbum(song)) return songs.indices.filter { songs[it].artist == song.artist }
        val album = AlbumKey.of(song, byArtist)
        return songs.indices.filter { AlbumKey.of(songs[it], byArtist) == album }.sortedWith(Comparator { a, b -> order.compare(songs[a], songs[b]) })
    }

    private fun hasAlbum(song: SongItem) = song.album.isNotBlank() && song.album != "Unknown Album"

    /** The audiobooks of [library], one for each book tag and author as in Audiobooks → Books. [order]: the files of one book in play order. */
    fun audiobooks(library: List<SongItem>, order: (List<File>) -> List<File>): List<VoiceTarget> =
        library.filter { it.album.isNotBlank() && it.album != "Unknown Book" }.groupBy { AlbumKey.of(it, byArtist = true) }.values.map { parts ->
            val first = parts.first()
            val by = AlbumKey.artistOf(first).takeIf { it != "Unknown Author" }.orEmpty()
            VoiceTarget(Item(Kind.AUDIOBOOK, first.album, by), order(parts.map { it.file }))
        }

    /** [labels]: the names of the playlist [files], as the Playlists screen shows them. */
    fun playlists(files: List<File>, labels: List<String>): List<VoiceTarget> =
        files.mapIndexed { i, f -> VoiceTarget(Item(Kind.PLAYLIST, f.nameWithoutExtension, label = labels[i]), listOf(f)) }

    /** The folder that all [files] are in (a book with a folder for each disc: the book folder). */
    fun commonFolder(files: List<File>): File? {
        var dir = files.firstOrNull()?.absoluteFile?.parentFile
        while (dir != null && !files.all { it.absolutePath.startsWith(dir!!.path + File.separator) }) dir = dir.parentFile
        return dir
    }
}
