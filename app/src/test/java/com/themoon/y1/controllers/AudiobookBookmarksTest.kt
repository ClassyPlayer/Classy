package com.themoon.y1.controllers

import com.themoon.y1.controllers.coverflow.AudiobookBookmarks
import com.themoon.y1.controllers.coverflow.AudiobookSeriesIndex
import com.themoon.y1.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class AudiobookBookmarksTest {
    private val root = File("/sdcard/Audiobooks")
    private val saved = HashMap<String, String>()
    private val library = ArrayList<SongItem>()

    private fun chapter(path: String, book: String, author: String = "Author", albumArtist: String = ""): File {
        val file = File(root, path)
        library += SongItem(file, file.nameWithoutExtension, author, book, "", "", albumArtist)
        return file
    }

    private fun songOf(file: File) = library.firstOrNull { it.file == file }

    /** What the player saves while [file] plays; the series bookmark as savePlaybackState writes it. */
    private fun play(file: File) {
        for (key in AudiobookBookmarks.keysFor(file, listOf(root), songOf(file))) saved[key] = file.absolutePath
        AudiobookSeriesIndex.seriesFolderForFile(library, listOf(root), file)?.let {
            saved[AudiobookBookmarks.seriesKey(it)] = file.absolutePath
        }
    }

    private fun start(files: List<File>, folder: File? = null, series: File? = null): File =
        files[AudiobookBookmarks.startIndex(files, folder, series, ::songOf) { saved[it] }]

    @Test fun booksInTheRootKeepTheirChapterWhenAnotherBookPlays() {
        val a = listOf(chapter("a1.mp3", "Book A"), chapter("a2.mp3", "Book A"), chapter("a3.mp3", "Book A"))
        val b = listOf(chapter("b1.mp3", "Book B"), chapter("b2.mp3", "Book B"))
        play(a[1])
        play(b[1])
        assertEquals(a[1], start(a, root))
        assertEquals(b[1], start(b, root))
    }

    @Test fun booksWithOneTitleStayApartByAuthor() {
        val one = listOf(chapter("1a.mp3", "Poems", "One"), chapter("1b.mp3", "Poems", "One"))
        val two = listOf(chapter("2a.mp3", "Poems", "Two"), chapter("2b.mp3", "Poems", "Two"))
        play(one[1])
        play(two[0])
        assertEquals(one[1], start(one))
        assertEquals(two[0], start(two))
    }

    @Test fun booksInOneFolderKeepTheirChapter() {
        val folder = File(root, "Mixed")
        val a = listOf(chapter("Mixed/a1.mp3", "Book A"), chapter("Mixed/a2.mp3", "Book A"))
        val b = listOf(chapter("Mixed/b1.mp3", "Book B"))
        play(a[1])
        play(b[0])
        assertEquals(a[1], start(a, folder))
    }

    @Test fun looseFilesOfASeriesFolderKeepTheirChapter() {
        val saga = File(root, "Saga")
        val m4b = chapter("Saga/One.m4b", "One")
        chapter("Saga/Three.m4b", "Three")
        chapter("Saga/01.mp3", "Two")
        val second = chapter("Saga/02.mp3", "Two")
        val other = AudiobookSeriesIndex.bookEntries(library, saga, null).single { it.isOther }
        play(second)
        play(m4b)
        assertEquals(second, start(other.audioFiles, other.folder, other.seriesFolder))
    }

    @Test fun bookmarksFromBeforeTheBookKeyStillWorkAndComeFirst() {
        val folder = File(root, "Book")
        val files = listOf(chapter("Book/1.mp3", "Book"), chapter("Book/2.mp3", "Book"), chapter("Book/3.mp3", "Book"))
        saved["audiobook_last_in_/sdcard/Audiobooks/Book"] = files[1].absolutePath
        assertEquals(files[1], start(files, folder))
        saved.clear()
        saved["audiobook_series_last_book_/sdcard/Audiobooks/Book"] = files[2].absolutePath
        assertEquals(files[2], start(files, null, folder))
        saved.clear()
        saved["last_played_audiobook_path"] = files[1].absolutePath
        assertEquals(files[1], start(files))
    }

    @Test fun aFileWithNoBookTagHasNoBookKey() {
        val a = listOf(chapter("a1.mp3", "Unknown Book"), chapter("a2.mp3", "Unknown Book"))
        // SongItem makes it "Unknown Album"
        val blank = chapter("b.mp3", " ")
        for (file in listOf(a[0], blank, File(root, "new.mp3"))) {
            assertEquals(listOf("last_played_audiobook_path"), AudiobookBookmarks.keysFor(file, listOf(root), songOf(file)))
        }
        assertEquals(a[0], start(a))
    }

    @Test fun aSavedFileThatIsGoneStartsAtTheFirstFile() {
        val gone = chapter("a0.mp3", "Book A")
        play(gone)
        assertEquals("a1.mp3", start(listOf(chapter("a1.mp3", "Book A"), chapter("a2.mp3", "Book A"))).name)
    }
}
