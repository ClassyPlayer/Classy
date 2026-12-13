package com.themoon.y1.models

/**
 * One String object for each text. The tracks of an album have the same album, artist, year and genre: from the
 * library cache each track got its own copy (a String and its char array, 8 texts for each track). The GC pause of
 * Android 4.4 follows the number of live objects, so shared texts make each pause shorter.
 */
class TextPool {
    private val texts = HashMap<String, String>()

    fun of(text: String): String = texts.getOrPut(text) { text }
}
