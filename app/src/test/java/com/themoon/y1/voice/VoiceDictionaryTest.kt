package com.themoon.y1.voice

import com.themoon.y1.voice.VoiceMatcher.Decision
import com.themoon.y1.voice.VoiceMatcher.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/** The entries are lines of the real files. */
class VoiceDictionaryTest {

    private fun dictionary(japanese: Boolean, vararg lines: String) = VoiceDictionary(
        ByteBuffer.wrap(lines.map { it + "\n" }.sortedWith { a, b -> compareBytes(a.toByteArray(), b.toByteArray()) }.joinToString("").toByteArray()), japanese
    )

    private fun compareBytes(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
        return a.size - b.size
    }

    private val ja = dictionary(
        true, "米津\t\tよねづ,よねきつ,よねつ", "玄師\t\tげんし\tけんし", "米\tこめ,べい", "久石譲\t\t\t\tひさいし じょう", "宇多田\t\tうただ", "奈々\t\t\tなな",
        "海\tうみ,かい\tかい\tかい,うみ", "幽霊\tゆうれい", "月\tつき,がつ", "灯\tひ,とう", "灯り\tあかり", "感電\tかんでん", "感\tかん", "天音\t\t\tあまね,そらね", "戦い\tたたかい"
    )
    private val zh = dictionary(
        false, "袁\tyuan", "思\tsi,sai", "翰\than", "米\tmi", "津\tjin", "玄\txuan", "師\tshi", "重\tzhong,chong", "重庆\tchong qing", "夜\tye", "色\tse,shai", "海\thai"
    )

    private fun VoiceDictionary.said(word: String) = read(word).map { it.parts.joinToString(" ") }

    @Test
    fun aNameIsAFamilyNameAndAGivenName() {
        assertEquals("よねづ けんし", ja.said("米津玄師").first())
        assertEquals(listOf("ひさいし じょう"), ja.said("久石譲"))
        assertEquals("うただ ヒカル", ja.said("宇多田ヒカル").first())
        assertEquals(listOf("あまね", "そらね"), ja.said("天音"))
        assertEquals("yuan si han", zh.said("袁思翰").first())
    }

    @Test
    fun aTitleIsReadByItsLongestWords() {
        assertEquals("うみのゆうれい", ja.said("海の幽霊").first())
        assertEquals("つきあかり", ja.said("月灯り").first())
        assertEquals("かんでん", ja.said("感電").first())
        assertEquals("たたかいのあと", ja.said("戦いのあと").first())
        assertEquals("chong qing", zh.said("重庆").first().replace("  ", " "))
    }

    /** The kana at the start belongs to the word: 巡り alone is "meguri", and 飯 alone is "meshi". */
    @Test
    fun aWordCanStartWithKana() {
        val d = dictionary(true, "お巡り\tおまわり", "巡り\tめぐり", "ご飯\tごはん", "飯\tめし,はん", "花\tはな")
        assertEquals("おまわり", d.said("お巡り").first())
        assertEquals("はなとごはん", d.said("花とご飯").first())
        assertEquals("おはな", d.said("お花").first())
        assertTrue(d.read("お龍").isEmpty())
    }

    @Test
    fun aNameWithAnUnknownCharacterHasNoReading() {
        assertTrue(ja.read("海龍").isEmpty())
        // Kana: not Chinese
        assertTrue(zh.read("海の").isEmpty())
        assertTrue(dictionary(true).read("海").isEmpty())
    }

    /** A truncated or damaged file returns no reading instead of throwing. */
    @Test
    fun aTruncatedFileDoesNotThrow() {
        for (raw in listOf("", "米", "米津", "米津\t", "感\tかん\n米津")) {
            val d = VoiceDictionary(ByteBuffer.wrap(raw.toByteArray()), japanese = true)
            assertTrue(raw, d.read("米津玄師").isEmpty())
        }
    }

    @Test
    fun everyEntryOfTheFileIsFound() {
        val keys = (0x4e00..0x4e00 + 300).map { it.toChar().toString() }
        val all = dictionary(true, *keys.mapIndexed { i, k -> "$k\t" + "あ".repeat(i % 7 + 1) }.toTypedArray())
        for ((i, k) in keys.withIndex()) assertEquals("あ".repeat(i % 7 + 1), all.said(k).single())
    }

    @Test
    fun theSoundCodesAreNearToWhatTheModelWrites() {
        assertEquals("eonesokence", VoiceSounds.ofName("米津玄師", listOf(ja)).first())
        assertEquals("kenceoneso", VoiceSounds.ofOtherOrder("米津玄師", listOf(ja)).first())
        assertEquals(emptyList<String>(), VoiceSounds.ofOtherOrder("Muse", listOf(ja)))
        // Each dictionary in turn: the language is not known
        assertEquals(listOf("eonesokence", "metcencence"), VoiceSounds.ofName("米津玄師", listOf(ja, zh)).take(2))
        // Two scripts in one word
        assertEquals("hamos", VoiceSounds.ofName("海Muse", listOf(dictionary(false, "海\tha"))).first())
        // しょ is one sound, and じ keeps its consonant ("jo")
        assertEquals("co", VoiceSounds.ofName("しょう").first())
        assertEquals("dco", VoiceSounds.ofName("じょう").first())
        assertEquals("tcontcen", Pinyin.code("chong qing"))
        assertEquals("cen", Pinyin.code("xuan"))
    }

    @Test
    fun aNameInCharactersIsFoundInTheTwoOrders() {
        val tracks = listOf(Track("米津玄師", "感電"), Track("米津玄師", "海の幽霊"), Track("袁思翰", "夜色"), Track("Nirvana", "Lithium"), Track("Måneskin", "Beggin'"))
        val names = VoiceNames(bySound = true, dictionaries = listOf(ja, zh))
        val matcher = VoiceMatcher(tracks, bySound = true, names = names)
        fun best(ipa: String): String = (VoiceMatcher.decide(matcher.search(ipa), bySound = true) as Decision.Play).hit.label
        assertEquals("米津玄師", best("kɛnʃijonɛzu"))
        assertEquals("米津玄師", best("jonedzɯkeɴɕi"))
        assertEquals("米津玄師 – 感電", best("jonedzɯkeɴɕikandeɴ"))
        assertEquals("米津玄師 – 海の幽霊", best("kenʃijonezuuminojɯːɾeː"))
        assertEquals("袁思翰", best("ɥɛnsɨxan"))

        val file = File.createTempFile("voice-names", ".tsv").apply { deleteOnExit() }
        names.save(file, "1")
        val saved = VoiceNames.load(file, "1").getValue("米津玄師")
        assertEquals(names.of("米津玄師").sounds, saved.sounds)
        assertEquals(names.of("米津玄師").otherOrder, saved.otherOrder)
    }
}
