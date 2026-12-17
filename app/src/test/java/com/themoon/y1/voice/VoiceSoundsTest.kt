package com.themoon.y1.voice

import com.themoon.y1.voice.VoiceMatcher.Decision
import com.themoon.y1.voice.VoiceMatcher.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The IPA of the phrases is written by hand, in the style of the model. The three "sample" texts are its real output. */
class VoiceSoundsTest {

    private val tracks = listOf(
        Track("Arctic Monkeys", "505"), Track("Arctic Monkeys", "Fireside"), Track("Muse", "Starlight"), Track("Muse", "Hysteria"),
        Track("Daft Punk", "Get Lucky feat. Pharrell Williams"), Track("Pink Floyd", "Wish You Were Here"),
        Track("Billie Eilish", "wish you were gay"), Track("Billie Eilish", "bad guy"), Track("Billie Eilish", "my boy"),
        Track("Tame Impala", "The Less I Know the Better"), Track("Coldplay", "Viva la vida"), Track("Coldplay", "Violet Hill"),
        Track("The Killers", "Mr. Brightside"), Track("Queen", "Bohemian Rhapsody"), Track("Placebo", "Every You Every Me"),
        Track("Dawid Podsiadło", "Małomiasteczkowy"), Track("Myslovitz", "Długość dźwięku samotności"),
        Track("Rammstein", "Du hast"), Track("Shakira", "Ojos así"), Track("Кино", "Группа крови"),
        Track("아이유", "좋은 날"), Track("YOASOBI", "アイドル"), Track("周杰倫", "晴天"),
    )
    private val matcher = VoiceMatcher(tracks, bySound = true)

    /** The label of the best match, which must also be good enough to play. */
    private fun best(ipa: String): String {
        val decision = VoiceMatcher.decide(matcher.search(ipa), bySound = true)
        assertTrue("$ipa: no clear result", decision is Decision.Play)
        return (decision as Decision.Play).hit.label
    }

    @Test
    fun englishNamesAreFound() {
        assertEquals("Arctic Monkeys – 505", best("ɑɹktɪkmʌŋkizfaɪvoʊfaɪv"))
        assertEquals("Muse – Starlight", best("mjuzstɑɹlaɪt"))
        assertEquals("Daft Punk – Get Lucky feat. Pharrell Williams", best("dæftpʌŋkɡɛtlʌki"))
        assertEquals("Pink Floyd – Wish You Were Here", best("pɪŋkflɔɪdwɪʃjuwɚhɪɹ"))
        assertEquals("Billie Eilish – bad guy", best("bɪliaɪlɪʃbædɡaɪ"))
        assertEquals("Tame Impala – The Less I Know the Better", best("teɪmɪmpɑləðəlɛsaɪnoʊðəbɛɾɚ"))
        assertEquals("The Killers – Mr. Brightside", best("ðəkɪlɚzmɪstɚbɹaɪtsaɪd"))
        assertEquals("Queen – Bohemian Rhapsody", best("kwinboʊhimiənɹæpsədi"))
    }

    @Test
    fun namesOfOtherLanguagesAreFound() {
        assertEquals("Coldplay – Viva la vida", best("koʊldpleɪvivalaviða"))
        assertEquals("Dawid Podsiadło – Małomiasteczkowy", best("davitpɔtɕadwɔmawɔmjastɛt͡ʂkɔvɨ"))
        assertEquals("Myslovitz – Długość dźwięku samotności", best("mɨslɔvitsdwuɡɔɕt͡ɕd͡ʑvjɛŋkusamɔtnɔɕt͡ɕi"))
        assertEquals("Rammstein – Du hast", best("ʁamʃtaɪnduːhast"))
        assertEquals("Shakira – Ojos así", best("ʃakiɾaoxosasi"))
        assertEquals("Кино – Группа крови", best("kʲinoɡrupakrovʲɪ"))
        assertEquals("아이유 – 좋은 날", best("aijutɕoɯnnal"))
        assertEquals("YOASOBI – アイドル", best("joasobiaidoɾɯ"))
    }

    @Test
    fun theTitleCanComeFirst() {
        assertEquals("Arctic Monkeys – 505", best("faɪvoʊfaɪvbaɪɑɹktɪkmʌŋkiz"))
    }

    @Test
    fun aPlayAtTheStartDoesNotCountButPlaceboStays() {
        assertEquals("Muse – Hysteria", best("pleɪmjuzhɪstɪɹiə"))
        assertEquals("Placebo – Every You Every Me", best("pləsiboʊɛvɹijuɛvɹimi"))
    }

    @Test
    fun anArtistAloneGivesTheArtist() {
        assertEquals("Arctic Monkeys", best("ɑɹktɪkmʌŋkiz"))
        assertEquals("Shakira", best("ʃakiɾa"))
    }

    /** The real output of the model for its three sample recordings: long speech that is no song. */
    @Test
    fun otherSpeechPlaysNothing() {
        for (sample in listOf(
            "æsknɑtwʌtjɔɹkʌntɹikændufɔɹjuæskwʌtjukændufɔjɔɹkʌntɹi",
            "aləːshaːtaɪnɛndənuːɐdiːvʊʀsthɑːttsvaɪ",
            "tweɪwɔtswɔlɤtɕjɛʂɑʊxaɪxənmalanwɔɕjɑŋswɔtɤʂɨnɤpatɕjatʐukwɔtweɪwɔʊtɤjɛntjoʊkanɪɕintɕʰynɤ"
        )) {
            assertEquals(sample, Decision.None, VoiceMatcher.decide(matcher.search(sample), bySound = true))
        }
    }

    @Test
    fun theTwoSidesGiveTheSameCode() {
        assertEquals("ostreh", VoiceSounds.ofIpa("ˈɔstrɨx"))
        assertEquals("kakto", VoiceSounds.ofName("как-то").first())
        assertEquals(listOf("cakera"), VoiceSounds.ofName("Shakira"))
    }

    @Test
    fun aTrackWithAChineseTitleDoesNotAnswerToItsArtist() {
        val mixed = VoiceMatcher(listOf(Track("Yoasobi", "群青"), Track("Yoasobi", "アイドル")), bySound = true)
        val hit = mixed.search("joasobi").first()
        assertEquals(VoiceMatcher.Kind.ARTIST, hit.kind)
        assertEquals(listOf(0, 1), hit.tracks)
    }

    /** Real output of the model on the Y2 for a Polish voice: 79 points, 22 more than the next one. */
    @Test
    fun aSoundMatchPlaysAtALowerScoreWithAClearLead() {
        fun hit(score: Int, track: Int) = VoiceMatcher.Hit(VoiceMatcher.Kind.TRACK, score, listOf(track), "")
        val hits = matcher.search("ammaimpaladɛlashiknofdebɛtter")
        assertEquals("Tame Impala – The Less I Know the Better", hits.first().label)
        assertTrue(VoiceMatcher.decide(hits, bySound = true) is Decision.Play)
        assertTrue(VoiceMatcher.decide(listOf(hit(79, 1), hit(57, 2))) is Decision.Choose)
        assertTrue(VoiceMatcher.decide(listOf(hit(74, 1), hit(57, 2)), bySound = true) is Decision.Choose)
        assertTrue(VoiceMatcher.decide(listOf(hit(82, 1), hit(75, 2)), bySound = true) is Decision.Choose)
    }

    /** With the screen off, ordinary talk must not start a song ("What time is it" had 75 and 70 points). */
    @Test
    fun withTheScreenOffASoundMatchNeedsALead() {
        fun hits(first: Int, second: Int) = listOf(first, second).mapIndexed { i, s -> VoiceMatcher.Hit(VoiceMatcher.Kind.TRACK, s, listOf(i), "") }
        assertEquals(null, VoiceMatcher.blindChoice(hits(75, 70), bySound = true))
        assertEquals(74, VoiceMatcher.blindChoice(hits(74, 60), bySound = true)?.score)
        assertEquals(75, VoiceMatcher.blindChoice(hits(75, 70))?.score)
    }

    /** Their sound needs a dictionary: no entry is better than a wrong one. */
    @Test
    fun aNameWithChineseCharactersHasNoCode() {
        assertTrue(VoiceSounds.ofName("晴天").isEmpty())
        assertTrue(VoiceSounds.ofName("残酷な天使").isEmpty())
    }
}
