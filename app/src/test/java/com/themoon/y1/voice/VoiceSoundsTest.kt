package com.themoon.y1.voice

import com.themoon.y1.voice.VoiceMatcher.Decision
import com.themoon.y1.voice.VoiceMatcher.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The IPA of the phrases is written by hand, in the style of the model, if a test does not say that it is real output. */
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

    /** Real output of the model on the Y2 for the macOS voices Yuna, Milena and Lesya. With the signs read one by one, none of them played in a library of 2,300 songs. */
    @Test
    fun koreanRussianAndUkrainianNamesPlay() {
        val library = VoiceMatcher(tracks + listOf(
            Track("태연", "만약에"), Track("백예린", "산책"), Track("김광석", "서른 즈음에"), Track("성시경", "거리에서"), Track("이소라", "바람이 분다"),
            Track("윤도현", "사랑했나봐"), Track("Океан", "Молоко"), Track("Нервы", "Ничего хорошего"), Track("Молчат Дома", "Судно"),
            Track("Чиж и Ко", "Вечная молодость"), Track("Тартак", "Щастя"), Track("Один в каное", "Голос"), Track("Алина Паш", "Гори")
        ), bySound = true)
        for ((ipa, label) in listOf(
            "tegerin" to "백예린", "kimgwæŋsəp" to "김광석", "soŋʃigjəŋkɑrijeɪsɑl" to "성시경 – 거리에서",
            "pæɾæmijbyndæ" to "이소라 – 바람이 분다", "seræŋheŋdæbæ" to "윤도현 – 사랑했나봐", "aɪjutʃoəndaj" to "아이유 – 좋은 날",
            "mɨlɑko" to "Океан – Молоко", "niʈʂɨvʌxarʌʂɨva" to "Нервы – Ничего хорошего", "mɑltʃjækdɑma" to "Молчат Дома",
            "viʈʂnɑʲamʌɭɑdasts" to "Чиж и Ко – Вечная молодость", "ʂʈʂɑstsʲa" to "Тартак – Щастя", "hollos" to "Один в каное – Голос",
            "hore" to "Алина Паш – Гори"
        )) {
            val decision = VoiceMatcher.decide(library.search(ipa), bySound = true)
            assertTrue("$label: no clear result", decision is Decision.Play)
            // A title alone: its only track
            val hit = (decision as Decision.Play).hit
            assertTrue("$label: ${hit.label}", hit.label == label || label.endsWith(" – " + hit.label))
        }
    }

    @Test
    fun koreanSignsChangeTheSoundsNextToThem() {
        fun check(name: String, code: String) = assertEquals(name, listOf(code), VoiceSounds.ofName(name))
        // The last consonant goes to the next sign, and ㅎ has no sound there
        check("좋은", "tcon"); check("밝은", "palgon"); check("넓은", "nolbon"); check("없어", "opso"); check("만약에", "maneage"); check("사랑은", "saranon")
        // ㅎ with another consonant
        check("좋다", "tcota"); check("국화", "kokoa"); check("잊혀진", "etceodcen")
        // n, l and m
        check("작년", "tcaneon"); check("앞날", "amnal"); check("설날", "solal"); check("신라", "cela"); check("종로", "tcono"); check("거리", "kore")
        // "Gachi", "shigan"
        check("같이", "katce"); check("시간", "cegan")
        check("부산", "posan"); check("아기", "age")
    }

    @Test
    fun aCyrillicNameIsReadInItsLanguage() {
        // Ukrainian letters
        assertEquals(listOf("hest", "gest"), VoiceSounds.ofName("Гість"))
        assertEquals(listOf("ctcaste"), VoiceSounds.ofName("Щасті"))
        // Russian letters
        assertEquals(listOf("vehod"), VoiceSounds.ofName("Выход"))
        // No letter of only one language
        assertEquals(listOf("gorod", "garod", "horod"), VoiceSounds.ofName("Город"))
        assertEquals(listOf("cedrek", "ctcedrek"), VoiceSounds.ofName("Щедрик"))
    }

    @Test
    fun russianEndingsAndWeakO() {
        assertEquals(listOf("moloko", "malako"), VoiceSounds.ofName("Молоко"))
        assertEquals("netcevo", VoiceSounds.ofName("Ничего").first())
        assertEquals("sevodnea", VoiceSounds.ofName("Сегодня").first())
        assertEquals("mnogo", VoiceSounds.ofName("Много").first())
        assertTrue("lego" in VoiceSounds.ofName("Лего"))
        assertTrue("dego" in VoiceSounds.ofName("Диего"))
    }

    /** The matcher multiplies the readings of the artist by those of the title. */
    @Test
    fun aNameHasAtMostFourReadings() {
        for (name in listOf("Гоголь Бордело", "Город 505", "Щорс feat. Nobody", "The Город Orchestra", "Гурт Ґанок и Друзья Love")) {
            assertTrue(name, VoiceSounds.ofName(name).size in 1..4)
        }
    }

    @Test
    fun namesInOtherScriptsKeepTheirReadings() {
        assertEquals(listOf("arktekmonkes"), VoiceSounds.ofName("Arctic Monkeys"))
        assertEquals(listOf("tekelers", "dkelrs"), VoiceSounds.ofName("The Killers"))
        assertEquals(listOf("beonke"), VoiceSounds.ofName("Beyoncé"))
        assertEquals(listOf("davedpodseado", "doedpodseado"), VoiceSounds.ofName("Dawid Podsiadło"))
        assertEquals(listOf("dogoctcdcvekosamotnocse"), VoiceSounds.ofName("Długość dźwięku samotności"))
        assertEquals(listOf("oeosase", "odcosase"), VoiceSounds.ofName("Ojos así"))
        assertEquals(listOf("dohast", "dahast"), VoiceSounds.ofName("Du hast"))
        assertEquals(listOf("moterhead"), VoiceSounds.ofName("Motörhead"))
        assertEquals(listOf("segoros", "segros"), VoiceSounds.ofName("Sigur Rós"))
        assertEquals(listOf("decte"), VoiceSounds.ofName("Die Ärzte"))
        assertEquals(listOf("vokelenda"), VoiceSounds.ofName("Você é linda"))
        assertEquals(listOf("feveofeve", "faevofaev"), VoiceSounds.ofName("505"))
        assertEquals(listOf("aedoro"), VoiceSounds.ofName("アイドル"))
        assertEquals(listOf("sakora"), VoiceSounds.ofName("さくら"))
    }
}
