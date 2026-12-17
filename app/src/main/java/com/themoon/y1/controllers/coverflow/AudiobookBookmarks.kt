package com.themoon.y1.controllers.coverflow

import com.themoon.y1.models.AlbumKey
import com.themoon.y1.models.SongItem
import java.io.File

/**
 * Which saved keys hold the current file of an audiobook, and the file that a book starts from. No Android types.
 *
 * A folder key is not enough: books can share a folder (the Audiobooks root, the loose files of a series folder), and
 * then the folder names only the book that played last. So the book tag and the author have a key too.
 */
object AudiobookBookmarks {
    /** The audiobook file that played last, of all books. */
    const val LAST_PLAYED = "last_played_audiobook_path"

    /** The album of a file with no book tag (the library scan, [SongItem]): many books can have it. */
    private val NO_BOOK = listOf("Unknown Book", "Unknown Album")

    fun folderKey(folder: File): String = "audiobook_last_in_${folder.absolutePath}"

    fun seriesKey(series: File): String = "audiobook_series_last_book_${series.absolutePath}"

    /** The key of the book of [song], by book tag and author; null when the file has no book tag. */
    fun bookKey(song: SongItem): String? =
        if (song.album.isBlank() || NO_BOOK.any { it.equals(song.album.trim(), ignoreCase = true) }) null
        // Always with the author: the key must not change with the Group Albums setting
        else "audiobook_last_of_${AlbumKey.of(song, byArtist = true)}"

    /** The keys that get the path of [file] while it plays. */
    fun keysFor(file: File, roots: List<File>, song: SongItem?): List<String> =
        listOf(LAST_PLAYED) + AudiobookSeriesIndex.foldersAbove(roots, file).map { folderKey(it) } +
            listOfNotNull(song?.let { bookKey(it) })

    /** The position in [files] (one book, in play order) to start from; 0 when no saved file is one of them. */
    fun startIndex(
        files: List<File>, folder: File?, series: File?, songOf: (File) -> SongItem?, saved: (String) -> String?
    ): Int {
        val positions = HashMap<String, Int>()
        files.forEachIndexed { i, f -> positions[f.absolutePath] = i }
        for (key in listOfNotNull(folder?.let { folderKey(it) }, series?.let { seriesKey(it) }, LAST_PLAYED)) {
            positions[saved(key)]?.let { return it }
        }
        // Last, so the bookmarks from before the book key count as they did. Files with more than one book: the furthest.
        return files.mapNotNull { f -> songOf(f)?.let { bookKey(it) } }.distinct().mapNotNull { positions[saved(it)] }.maxOrNull() ?: 0
    }
}
