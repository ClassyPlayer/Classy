package com.themoon.y1.voice

import java.text.Normalizer

/**
 * Finds the library entries that a spoken phrase names. The phrase comes from a small speech model, so it has
 * errors ("Bing Floyd", "Tame in Paula"): each entry gets a score from 0 to 100 for how close its text is.
 * Entries: a track ("artist title"), a title alone (all the tracks with that title), an artist (all the tracks).
 */
class VoiceMatcher(tracks: List<Track>) {

    /** [artists]: each artist of a tag with more than one ("A;B" is A and B). Each one also finds the track. */
    class Track(val artist: String, val title: String, val artists: List<String> = emptyList())

    enum class Kind { TRACK, TITLE, ARTIST }

    /** [tracks] are indices in the list that the matcher was made from. [label] is the text for a list row. */
    class Hit(val kind: Kind, val score: Int, val tracks: List<Int>, val label: String)

    private class Entry(val kind: Kind, key: String, val label: String) {
        val key: ByteArray = codes(key)
        val joined: ByteArray = codes(key.replace(" ", ""))
        val tracks = ArrayList<Int>(1)
    }

    private val entries: List<Entry>
    private val artistOf: Array<String>

    init {
        // An artist has many tracks: its name is made plain one time
        val plainArtists = HashMap<String, String>()
        artistOf = Array(tracks.size) { i -> plainArtists.getOrPut(tracks[i].artist) { normalize(tracks[i].artist) } }
        val byKey = HashMap<String, Entry>(tracks.size * 3)
        val list = ArrayList<Entry>(tracks.size * 2)
        fun entry(kind: Kind, key: String, label: String): Entry? {
            if (key.isEmpty()) return null
            return byKey.getOrPut("${kind.ordinal}:$key") { Entry(kind, key, label).also { list.add(it) } }
        }
        for ((i, t) in tracks.withIndex()) {
            val artist = artistOf[i]
            val title = normalize(t.title)
            // A title with no plain text (other script) has no track or title entry, but its artist has one
            entry(Kind.ARTIST, artist, t.artist)?.tracks?.add(i)
            // Each artist of a tag with more than one: its own artist entry and its own "artist title" entry
            if (t.artists.size > 1) {
                for (name in t.artists) {
                    val one = plainArtists.getOrPut(name) { normalize(name) }
                    if (one == artist) continue
                    entry(Kind.ARTIST, one, name)?.tracks?.let { if (it.lastOrNull() != i) it.add(i) }
                    if (title.isNotEmpty() && one.isNotEmpty()) {
                        entry(Kind.TRACK, "$one $title", "$name – ${t.title}")?.let { if (it.tracks.isEmpty()) it.tracks.add(i) }
                    }
                }
            }
            if (title.isEmpty()) continue
            // The same artist and title again (another album): the first one is enough
            entry(Kind.TRACK, if (artist.isEmpty()) title else "$artist $title", "${t.artist} – ${t.title}")?.let { if (it.tracks.isEmpty()) it.tracks.add(i) }
            entry(Kind.TITLE, title, t.title)?.tracks?.add(i)
        }
        entries = list
    }

    /** The best [limit] entries for [phrase], best first. Entries for the same tracks appear one time. */
    fun search(phrase: String, limit: Int = 4): List<Hit> {
        val queries = queries(phrase).map { Query(it.first) to Query(it.second) }
        if (queries.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, Entry>>()
        var floor = MIN_SCORE
        for (e in entries) {
            var best = 0
            for (q in queries) {
                best = maxOf(best, q.first.score(e.key, floor), q.second.score(e.joined, floor))
            }
            if (best >= floor) {
                scored.add(best to e)
                // Keep the list short: after enough hits, only better ones matter
                if (scored.size > 64) {
                    scored.sortByDescending { it.first }
                    while (scored.size > 32) scored.removeAt(scored.size - 1)
                    floor = maxOf(floor, scored.last().first)
                }
            }
        }
        // Best score first; for the same score the more exact kind (a track before its title before an artist)
        scored.sortWith(compareByDescending<Pair<Int, Entry>> { it.first }.thenBy { it.second.kind.ordinal })
        val hits = ArrayList<Hit>()
        val seen = HashSet<List<Int>>()
        for ((s, e) in scored) {
            val distinct = distinctTracks(e)
            if (!seen.add(distinct)) continue
            hits.add(Hit(e.kind, s, distinct, e.label))
            if (hits.size == limit) break
        }
        return hits
    }

    /** A title entry has each copy of a track (one for each album): keep one for each artist. */
    private fun distinctTracks(e: Entry): List<Int> {
        if (e.kind != Kind.TITLE || e.tracks.size == 1) return e.tracks
        val artists = HashSet<String>()
        return e.tracks.filter { artists.add(artistOf[it]) }
    }

    /**
     * One phrase, ready to compare with many entries. The length of the longest common subsequence comes from the
     * bit-parallel method (Hyyrö 2004): one pass over the entry with a few 64-bit operations for each character.
     * A plain table needs length × length steps, which took 18 s for a library of 5,000 tracks on the Y2 (Dalvik).
     */
    internal class Query(text: String) {
        private val code: ByteArray = codes(if (text.length > MAX_LENGTH) text.substring(0, MAX_LENGTH) else text)
        private val length = code.size
        private val used: Long = if (length == 0) 0L else (-1L ushr (64 - length))
        private val masks = LongArray(SLOTS).also { m -> for (i in 0 until length) m[code[i].toInt()] = m[code[i].toInt()] or (1L shl i) }

        /** 0 to 100: twice the common subsequence over the two lengths (100 = the same text). 0 when it is below [floor] from the lengths alone. */
        fun score(other: ByteArray, floor: Int = 0): Int {
            val m = other.size
            if (length == 0 || m == 0) return 0
            val total = length + m
            if (200 * minOf(length, m) / total < floor) return 0
            var v = -1L
            for (c in other) {
                val u = v and masks[c.toInt()]
                v = (v + u) or (v - u)
            }
            val common = length - java.lang.Long.bitCount(v and used)
            return 200 * common / total
        }

        private companion object {
            const val MAX_LENGTH = 63
        }
    }

    companion object {
        /** Entries below this score are never a result. */
        const val MIN_SCORE = 55

        private const val SLOTS = 38

        private val WORDS = HashMap<String, String>().apply {
            put("zero", "o"); put("oh", "o"); put("mister", "mr"); put("and", "&"); put("versus", "vs")
        }
        private val DIGITS = arrayOf("o", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

        /** The characters of a plain text as small numbers: a–z, 0–9, the space, and one value for the rest. */
        internal fun codes(text: String): ByteArray = ByteArray(text.length) { i ->
            when (val c = text[i]) {
                in 'a'..'z' -> (c - 'a').toByte()
                in '0'..'9' -> (26 + (c - '0')).toByte()
                ' ' -> 36
                else -> 37
            }
        }

        /**
         * Lower case, no accents, no punctuation, no "(…)" and "feat. …" parts. Digits become spoken words, one
         * for each digit ("505" = "five o five"), because the model writes a number in either form.
         * No regular expressions: they are slow on the Y2, and a library has thousands of titles.
         */
        fun normalize(text: String): String {
            var s = text.lowercase()
            if (s.any { it.code > 127 }) s = Normalizer.normalize(s, Normalizer.Form.NFKD)
            val out = StringBuilder(s.length + 8)
            val word = StringBuilder()
            var depth = 0
            fun endWord(): Boolean {
                if (word.isEmpty()) return true
                val w = word.toString()
                word.setLength(0)
                // The rest names guests, not the track
                if (w == "feat" || w == "ft" || w == "featuring") return false
                if (out.isNotEmpty()) out.append(' ')
                out.append(WORDS[w] ?: w)
                return true
            }
            for (c in s) {
                when {
                    c == '(' || c == '[' -> { if (!endWord()) return out.toString(); depth++ }
                    c == ')' || c == ']' -> { if (depth > 0) depth-- }
                    depth > 0 -> {}
                    c in 'a'..'z' || c == '&' -> word.append(c)
                    c in '0'..'9' -> {
                        if (!endWord()) return out.toString()
                        word.append(DIGITS[c - '0'])
                        endWord()
                    }
                    // An apostrophe is inside a word ("don't" = "dont"); accents are marks after their letter
                    c == '\'' || c == '’' || Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> {}
                    else -> if (!endWord()) return out.toString()
                }
            }
            endWord()
            return out.toString()
        }

        /** The phrase as said, and "X by Y" also as "Y X". Each with its text without spaces ("cold play" = "coldplay"). */
        internal fun queries(phrase: String): List<Pair<String, String>> {
            var q = normalize(phrase)
            if (q.startsWith("play ") && q.length > 8) q = q.substring(5)
            if (q.isEmpty()) return emptyList()
            val list = arrayListOf(q)
            val by = q.indexOf(" by ")
            if (by > 0 && by + 4 < q.length) list.add(q.substring(by + 4) + " " + q.substring(0, by))
            return list.map { it to it.replace(" ", "") }
        }

        /** The score of two plain texts (see [Query.score]). */
        internal fun score(a: String, b: String, floor: Int = 0): Int = Query(a).score(codes(b), floor)

        /** What to do with the hits of [search]. */
        fun decide(hits: List<Hit>): Decision {
            val top = hits.firstOrNull() ?: return Decision.None
            if (top.score < CHOOSE_SCORE) return Decision.None
            val next = hits.getOrNull(1)
            val clear = top.score >= PLAY_SCORE && (next == null || top.score - next.score >= PLAY_MARGIN)
            // A title that several artists have needs a choice, also when the title is clear
            val oneThing = top.kind != Kind.TITLE || top.tracks.size == 1
            return if (clear && oneThing) Decision.Play(top) else Decision.Choose(hits)
        }

        /**
         * With the screen off nobody can choose from a list: the first of the close matches plays when it is at
         * least this good. Below it nothing plays (a noise or a talk in the room must not start a song).
         * 72 is a first estimate: unsure phrases with the right track first had 76 to 78, a noise had 63.
         */
        fun blindChoice(hits: List<Hit>): Hit? = hits.firstOrNull()?.takeIf { it.score >= BLIND_SCORE }

        const val BLIND_SCORE = 72
        const val PLAY_SCORE = 80
        const val PLAY_MARGIN = 6
        const val CHOOSE_SCORE = 62
    }

    sealed class Decision {
        object None : Decision()
        class Play(val hit: Hit) : Decision()
        class Choose(val hits: List<Hit>) : Decision()
    }
}
