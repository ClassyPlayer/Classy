package com.themoon.y1.voice

import com.themoon.y1.voice.VoiceMatcher.Decision
import com.themoon.y1.voice.VoiceMatcher.Kind
import com.themoon.y1.voice.VoiceMatcher.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceMatcherTest {
    private val tracks = listOf(
        Track("Arctic Monkeys", "505"),
        Track("Arctic Monkeys", "505"), // the same track on another album
        Track("Arctic Monkeys", "Fireside"),
        Track("Arctic Monkeys", "7"),
        Track("Muse", "Starlight"),
        Track("Muse", "Hysteria"),
        Track("Daft Punk", "Get Lucky feat. Pharrell Williams"),
        Track("Naughty Boy", "Get Lucky feat. Tanika"),
        Track("Pink Floyd", "Wish You Were Here"),
        Track("Billie Eilish", "wish you were gay"),
        Track("Billie Eilish", "bad guy"),
        Track("Billie Eilish", "my boy"),
        Track("Tame Impala", "The Less I Know the Better"),
        Track("Coldplay", "Viva la vida"),
        Track("Coldplay", "Violet Hill"),
        Track("The Killers", "Mr. Brightside"),
        Track("Queen", "Bohemian Rhapsody"),
        Track("Panic! at the Disco", "Bohemian Rhapsody"),
        Track("Ratatat", "Loud Pipes"),
        Track("Ratatat", "Wildcat"),
        Track("Capitão Fausto", "Amanhã tou Melhor"),
    )
    private val matcher = VoiceMatcher(tracks)

    private fun played(phrase: String): String {
        val d = VoiceMatcher.decide(matcher.search(phrase))
        assertTrue("$phrase: no clear result", d is Decision.Play)
        return (d as Decision.Play).hit.label
    }

    @Test
    fun theTextThatTheModelWritesFindsTheTrack() {
        // What Moonshine tiny wrote for the same spoken phrases (records of 2026-12-12)
        assertEquals("Arctic Monkeys – 505", played("Arctic monkeys 505"))
        assertEquals("Arctic Monkeys – 505", played("Arctic monkeys, five or five,"))
        assertEquals("Muse – Starlight", played("Muse starlight"))
        assertEquals("Daft Punk – Get Lucky feat. Pharrell Williams", played("Daft bunk, get lucky."))
        assertEquals("Pink Floyd – Wish You Were Here", played("Bing-foy'd, wish you were here."))
        assertEquals("Tame Impala – The Less I Know the Better", played("Tame in Paula, the less I know the better."))
        assertEquals("Coldplay – Viva la vida", played("Coldplay vivila vida,"))
        assertEquals("The Killers – Mr. Brightside", played("The killers, Mr. Brightside."))
        assertEquals("Billie Eilish – bad guy", played("Billy Eilish, \"bad guy\"."))
    }

    @Test
    fun wordsWrittenAsOneOrTwoAreTheSame() {
        assertEquals("Coldplay – Viva la vida", played("COLD PLAY VIVLAVIA"))
        assertEquals("Pink Floyd – Wish You Were Here", played("PINKFLUID WISH YOU ARE HERE"))
    }

    @Test
    fun anArtistAloneGivesAllTheArtistsTracks() {
        val hit = matcher.search("Rata tat").first()
        assertEquals(Kind.ARTIST, hit.kind)
        assertEquals(listOf(18, 19), hit.tracks)
        assertEquals("Capitão Fausto", played("Capitan fast"))
    }

    @Test
    fun aTitleAloneThatOneArtistHasPlays() {
        val d = VoiceMatcher.decide(matcher.search("Starlight"))
        assertTrue(d is Decision.Play)
        assertEquals(listOf(4), (d as Decision.Play).hit.tracks)
    }

    @Test
    fun aTitleThatTwoArtistsHaveNeedsAChoice() {
        val d = VoiceMatcher.decide(matcher.search("Bohemian Rhapsody"))
        assertTrue(d is Decision.Choose)
        assertEquals(listOf(16, 17), (d as Decision.Choose).hits.first().tracks)
    }

    @Test
    fun theSameTrackOnTwoAlbumsIsOneResult() {
        val hits = matcher.search("Arctic Monkeys 505")
        assertEquals(listOf(0), hits.first().tracks)
        assertEquals(1, hits.count { it.label == "Arctic Monkeys – 505" })
        // The title alone: the two copies are from one artist, so there is nothing to choose
        assertEquals(listOf(0), matcher.search("five o five").first().tracks)
    }

    @Test
    fun titleByArtistAndPlayAtTheStartAreUnderstood() {
        assertEquals("Muse – Starlight", played("Starlight by Muse"))
        assertEquals("Muse – Starlight", played("Play Muse Starlight"))
    }

    @Test
    fun textThatNamesNothingGivesNoResult() {
        assertEquals(Decision.None, VoiceMatcher.decide(matcher.search("4j laggity mish.")))
        assertEquals(Decision.None, VoiceMatcher.decide(matcher.search("")))
        assertEquals(Decision.None, VoiceMatcher.decide(emptyList()))
    }

    @Test
    fun anArtistIsFoundWithItsWordsInTheOtherOrder() {
        assertEquals("Daft Punk", played("Punk Daft"))
        assertEquals("Daft Punk – Get Lucky feat. Pharrell Williams", played("Punk Daft get lucky"))
        assertEquals("Eilish Billie", VoiceMatcher.otherOrder("Billie Eilish"))
        assertEquals("Guetta David J", VoiceMatcher.otherOrder("David J Guetta"))
        for (name in listOf("Muse", "The Killers", "Simon & Garfunkel", "Panic at the Disco", "")) assertEquals(null, VoiceMatcher.otherOrder(name))
    }

    private val trojkat = VoiceMatcher.Item(Kind.ALBUM, "Trójkąt warszawski", "Taco Hemingway", "Taco Hemingway – Trójkąt warszawski")

    @Test
    fun anAlbumIsFoundByItsNameAndWithItsArtist() {
        val songs = listOf(Track("Taco Hemingway", "Trójkąt"), Track("Taco Hemingway", "Marmur"), Track("Maria Koterbska", "Koncert warszawski"))
        val words = VoiceMatcher(songs, items = listOf(trojkat))
        assertEquals(Kind.ALBUM, words.search("trojkat warszawski").first().kind)
        assertEquals(0, words.search("hemingway taco trojkat warszawski").first().item)
        val sounds = VoiceMatcher(songs, bySound = true, items = listOf(trojkat))
        for (heard in listOf("trujkɔntvarʃafski", "takoxɛminɡwɛjtrujkɔntvarʃafski")) {
            val d = VoiceMatcher.decide(sounds.search(heard), bySound = true)
            assertEquals(heard, Kind.ALBUM, (d as Decision.Play).hit.kind)
        }
        // The song alone is still the song
        assertEquals("Taco Hemingway – Trójkąt", (VoiceMatcher.decide(sounds.search("takoxɛminɡwɛjtrujkɔnt"), true) as Decision.Play).hit.label)
    }

    @Test
    fun aSongAndAnAlbumWithOneNameAreAChoiceAndTheAlbumPlaysWithTheScreenOff() {
        for (bySound in listOf(false, true)) {
            val m = VoiceMatcher(listOf(Track("Taco Hemingway", "Marmur"), Track("Muse", "Starlight")), bySound,
                listOf(VoiceMatcher.Item(Kind.ALBUM, "Marmur", "Taco Hemingway")))
            val hits = m.search(if (bySound) "marmur" else "Marmur")
            assertTrue(VoiceMatcher.decide(hits, bySound) is Decision.Choose)
            assertEquals(Kind.ALBUM, VoiceMatcher.blindChoice(hits, bySound)?.kind)
        }
    }

    @Test
    fun songsAndArtistsCanBeLeftOut() {
        assertTrue(VoiceMatcher(tracks, songs = false).search("Starlight").none { it.kind.isSong })
        assertTrue(VoiceMatcher(tracks, artists = false).search("Muse").none { it.kind == Kind.ARTIST })
    }

    @Test
    fun aWeakMatchBySoundIsNoResult() {
        fun hit(score: Int) = VoiceMatcher.Hit(Kind.TRACK, score, listOf(0), "x")
        assertEquals(Decision.None, VoiceMatcher.decide(listOf(hit(63), hit(62)), bySound = true))
        assertEquals(listOf(70), (VoiceMatcher.decide(listOf(hit(70), hit(60)), bySound = true) as Decision.Choose).hits.map { it.score })
    }

    @Test
    fun normalizeMakesSpokenAndWrittenFormsEqual() {
        assertEquals("five o five", VoiceMatcher.normalize("505"))
        assertEquals("five o five", VoiceMatcher.normalize("Five oh five,"))
        assertEquals("capitao fausto", VoiceMatcher.normalize("Capitão Fausto"))
        assertEquals("mr brightside", VoiceMatcher.normalize("Mister Brightside"))
        assertEquals("get lucky", VoiceMatcher.normalize("Get Lucky (Radio Edit) feat. Pharrell Williams"))
        assertEquals("dont stop me now", VoiceMatcher.normalize("Don’t Stop Me Now"))
    }

    @Test
    fun withTheScreenOffOnlyAGoodFirstMatchPlays() {
        fun hit(score: Int) = VoiceMatcher.Hit(Kind.TRACK, score, listOf(0), "x")
        assertEquals(78, VoiceMatcher.blindChoice(listOf(hit(78), hit(73)))?.score)
        assertEquals(null, VoiceMatcher.blindChoice(listOf(hit(63), hit(60))))
        assertEquals(null, VoiceMatcher.blindChoice(emptyList()))
    }

    @Test
    fun anArtistIsFoundAlsoWhenItsTitlesHaveNoPlainText() {
        val m = VoiceMatcher(listOf(VoiceMatcher.Track("Muse", "東京"), VoiceMatcher.Track("Muse", "大阪")))
        val hit = m.search("muse", 5).first()
        assertEquals(Kind.ARTIST, hit.kind)
        assertEquals(listOf(0, 1), hit.tracks)
    }

    @Test
    fun eachArtistOfATagWithMoreThanOneFindsTheTrack() {
        val m = VoiceMatcher(listOf(
            VoiceMatcher.Track("Muse; Radiohead", "Starlight", listOf("Muse", "Radiohead")),
            VoiceMatcher.Track("Muse", "Hysteria", listOf("Muse"))
        ))
        val artist = m.search("muse", 5).first()
        assertEquals(Kind.ARTIST, artist.kind)
        assertEquals(listOf(0, 1), artist.tracks)
        val track = m.search("radiohead starlight", 5).first()
        assertEquals(Kind.TRACK, track.kind)
        assertEquals(100, track.score)
        assertEquals(listOf(0), track.tracks)
    }

    @Test
    fun aTrackAndAnArtistWithTheSameTextAreTwoEntries() {
        // "Queen" is a title of a track with no artist name, and an artist
        val m = VoiceMatcher(listOf(
            VoiceMatcher.Track("", "Queen"),
            VoiceMatcher.Track("Queen", "Bohemian Rhapsody"),
            VoiceMatcher.Track("Queen", "Under Pressure")
        ))
        val hits = m.search("queen", 5)
        val artist = hits.first { it.kind == VoiceMatcher.Kind.ARTIST }
        assertEquals(listOf(1, 2), artist.tracks)
        assertEquals(listOf(0), hits.first { it.kind == VoiceMatcher.Kind.TRACK && it.score == 100 }.tracks)
    }

    /** The plain table for the longest common subsequence: the reference for the fast method. */
    private fun plainScore(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        val t = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 1..a.length) for (j in 1..b.length) {
            t[i][j] = if (a[i - 1] == b[j - 1]) t[i - 1][j - 1] + 1 else maxOf(t[i - 1][j], t[i][j - 1])
        }
        return 200 * t[a.length][b.length] / (a.length + b.length)
    }

    @Test
    fun theFastScoreIsTheSameAsThePlainTable() {
        val texts = tracks.map { VoiceMatcher.normalize("${it.artist} ${it.title}") } +
            listOf("a", "ab", "five o five", "arctic monkeys five or five", "x".repeat(63), "the less i know the better tame impala and more words")
        for (a in texts) for (b in texts) {
            if (a.length <= 63) assertEquals("$a / $b", plainScore(a, b), VoiceMatcher.score(a, b))
        }
    }

    @Test
    fun aPhraseOverTheLimitUsesItsFirst63Characters() {
        val long = "arctic monkeys " + "five o five ".repeat(8)
        assertEquals(plainScore(long.substring(0, 63), "arctic monkeys five o five"), VoiceMatcher.score(long, "arctic monkeys five o five"))
    }

    @Test
    fun scoreIsTheShareOfCommonText() {
        assertEquals(100, VoiceMatcher.score("muse starlight", "muse starlight"))
        assertEquals(0, VoiceMatcher.score("abc", "xyz"))
        assertEquals(0, VoiceMatcher.score("", "abc"))
        // Below the floor from the lengths alone: no comparison, 0
        assertEquals(0, VoiceMatcher.score("ab", "abcdefghijklmnop", floor = 55))
    }

    /** "Sam – Mo" is heard as "samo": the sound where the two names meet comes one time. */
    @Test
    fun bySoundTheEndOfTheArtistAndTheStartOfTheTitleAreOneSound() {
        val m = VoiceMatcher(listOf(Track("Sam", "Mo"), Track("Sam", "Else")), bySound = true)
        val hits = m.search("s\u00E6mmo\u028A", 5)
        assertEquals(100, hits.first().score)
        assertEquals("Sam \u2013 Mo", (VoiceMatcher.decide(hits, bySound = true) as Decision.Play).hit.label)
    }

    @Test
    fun withTheScreenOffTwoAlbumsOfOneNameDoNotPlay() {
        val albums = listOf(VoiceMatcher.Item(Kind.ALBUM, "Home", "Alpha"), VoiceMatcher.Item(Kind.ALBUM, "Home", "Beta"))
        for (bySound in listOf(true, false)) {
            fun blind(tracks: List<Track>, items: List<VoiceMatcher.Item>) =
                VoiceMatcher.blindChoice(VoiceMatcher(tracks, bySound, items).search(if (bySound) "ho\u028Am" else "Home.", 5), bySound)?.kind
            assertEquals(null, blind(listOf(Track("Zed", "Home")), albums))
            assertEquals(null, blind(listOf(Track("Zed", "Other")), albums))
            assertEquals(Kind.ALBUM, blind(listOf(Track("Zed", "Home")), albums.take(1)))
            // One artist of that name is not a guess
            assertEquals(Kind.ARTIST, blind(listOf(Track("Home", "Other")), albums))
        }
        // With the artist it is clear which one
        val words = VoiceMatcher(listOf(Track("Zed", "Other")), items = albums)
        assertEquals(1, VoiceMatcher.blindChoice(words.search("Home by Beta", 5))?.item)
    }

    @Test
    fun aSearchWithNoBooksFindsTheSongBelowThem() {
        val books = (1..5).map { VoiceMatcher.Item(Kind.BOOK, "The Dark Side of the Moon", "Author $it") }
        val m = VoiceMatcher(listOf(Track("Zed", "The Dark Side of the Moons")), items = books)
        assertTrue(m.search("the dark side of the moon", 5).all { it.kind == Kind.BOOK })
        assertEquals(Kind.TITLE, m.search("the dark side of the moon", 5, books = false).first().kind)
    }
}
