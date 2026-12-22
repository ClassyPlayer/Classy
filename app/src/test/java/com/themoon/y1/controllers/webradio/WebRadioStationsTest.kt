package com.themoon.y1.controllers.webradio

import org.junit.Assert.assertEquals
import org.junit.Test

class WebRadioStationsTest {

    @Test
    fun readsTheNameOfEachAddressAndSkipsFilesAndComments() {
        val text = "\uFEFF#EXTM3U\r\n#EXTINF:-1,Groove Salad\r\nhttp://ice1.somafm.com/groovesalad\r\n" +
            "# a comment\r\n/sdcard/Music/song.mp3\r\nhttps://example.org/live/stream.mp3\r\n#EXTINF:-1,\r\nhttps://a.b/c\r\n"
        assertEquals(
            listOf(
                WebRadioStation("Groove Salad", "http://ice1.somafm.com/groovesalad"),
                WebRadioStation("example.org", "https://example.org/live/stream.mp3"),
                WebRadioStation("a.b", "https://a.b/c")
            ),
            WebRadioStations.parse(text)
        )
    }
}
