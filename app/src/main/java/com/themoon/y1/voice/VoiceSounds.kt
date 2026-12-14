package com.themoon.y1.voice

import java.text.Normalizer

/**
 * One rough sound code for the two sides of a search by sound: the IPA that the model writes ([ofIpa]) and the names
 * of the library ([ofName]). The language of a name is not known, so a name gets two readings: English rules, and "as
 * it is written" (near to Spanish, Polish, German and others).
 *
 * The code has three vowels (a, e, o) and the consonants b d f g h k l m n p r s t v, with c for "sh". Sounds that
 * speakers, languages or the model mix are one letter: z is s, "th" is t or d, w and u are o, y and i are e. The
 * short vowel of "the" (ə) is not written. Two equal letters next to each other are one, and there are no spaces,
 * because the model writes none.
 *
 * Cyrillic, Hangul and kana have their own tables. A name with Chinese characters has no code: their sound needs a dictionary.
 */
object VoiceSounds {

    /** The code of the IPA text that the model writes. Marks (length, tone, aspiration) and unknown signs are left out. */
    fun ofIpa(ipa: String): String {
        val out = StringBuilder(ipa.length)
        for (c in ipa) IPA[c]?.let { out.add(it) }
        return out.toString()
    }

    /** The readings of [name] with no doubles: none when it has no sounds that the tables know. */
    fun ofName(name: String): List<String> {
        val words = words(name)
        if (words.any { w -> w.any { isIdeograph(it) } }) return emptyList()
        val written = StringBuilder()
        val english = StringBuilder()
        for (word in words) {
            for (c in asWritten(word)) written.add(c)
            for (c in inEnglish(word)) english.add(c)
        }
        return listOf(written.toString(), english.toString()).filter { it.isNotEmpty() }.distinct()
    }

    /** The words of [name] in lower case, with no "(…)" and "feat. …" parts. A digit is its English word. */
    private fun words(name: String): List<String> =
        VoiceMatcher.normalize(name, allScripts = true).split(' ').filter { it.isNotEmpty() }

    private fun isIdeograph(c: Char): Boolean = c in '㐀'..'䶿' || c in '一'..'鿿' || c in '豈'..'﫿'

    private fun StringBuilder.add(code: String) { for (c in code) add(c) }

    private fun StringBuilder.add(c: Char) { if (isEmpty() || last() != c) append(c) }

    // ---- The model

    private val IPA: Map<Char, String> = HashMap<Char, String>().apply {
        fun all(signs: String, code: String) { for (c in signs) put(c, code) }
        all("aɑæʌɐɶ", "a")
        all("eɛiɪyʏøœɨɘjɥ", "e")
        all("oɔuʊɯɤɵʉɒwʍɰɞ", "o")
        all("bɓʙ", "b"); all("pɸ", "p"); all("dðɖɗᶑ", "d"); all("tθʈ", "t")
        all("gɡɣɟɠɢʛʄ", "g"); all("kcq", "k"); all("f", "f"); all("vβʋⱱ", "v")
        all("szɬɮ", "s"); all("ʃʒʂʐɕʑɧ", "c"); all("hħɦxχçʝʜ", "h")
        all("lɭʎʟɺ", "l"); all("mɱ", "m"); all("nŋɲɳɴ", "n"); all("rɹɻɽɾʀʁ˞", "r")
    }

    // ---- Names as they are written

    /** Longer ones first. */
    private val WRITTEN = listOf(
        "sch" to "c", "sh" to "c", "sz" to "c", "cz" to "tc", "rz" to "c", "ch" to "h", "ph" to "f", "th" to "t",
        "ck" to "k", "qu" to "k", "ou" to "o", "ce" to "se", "ci" to "se", "cy" to "se"
    )

    private val LETTERS: Map<Char, String> = HashMap<Char, String>().apply {
        for (c in "abdefghklmnoprstv") put(c, c.toString())
        put('c', "k"); put('i', "e"); put('j', "e"); put('q', "k"); put('u', "o"); put('w', "v"); put('x', "ks"); put('y', "e"); put('z', "s")
        for (c in "äöüøœěę") put(c, "e")
        for (c in "šśşșžżź") put(c, "c")
        for (c in "čć") put(c, "tc")
        put('ç', "s"); put('ß', "s"); put('ł', "o"); put('æ', "a"); put('þ', "t"); put('ð', "d"); put('đ', "d"); put('ı', "e")
        // Cyrillic
        val cyrillic = "а a б b в v г g д d е e ё eo ж c з s и e й e к k л l м m н n о o п p р r с s т t у o ф f х h ц ts ч tc ш c щ c ы e э e ю eo я ea і e ї e є e ґ g ў o"
        cyrillic.split(' ').chunked(2).forEach { (letter, code) -> put(letter[0], code) }
        // Hiragana (katakana are the same 0x60 later)
        val kana = "あ a い e う o え e お o か ka き ke く ko け ke こ ko が ga ぎ ge ぐ go げ ge ご go さ sa し ce す so せ se そ so " +
            "ざ sa じ dc ず so ぜ se ぞ so た ta ち tce つ tso て te と to だ da ぢ dce づ so で de ど do な na に ne ぬ no ね ne の no " +
            "は ha ひ he ふ fo へ he ほ ho ば ba び be ぶ bo べ be ぼ bo ぱ pa ぴ pe ぷ po ぺ pe ぽ po ま ma み me む mo め me も mo " +
            "や ea ゆ eo よ eo ゃ a ゅ o ょ o ら ra り re る ro れ re ろ ro わ oa を o ん n ぁ a ぃ e ぅ o ぇ e ぉ o"
        kana.split(' ').chunked(2).forEach { (letter, code) -> put(letter[0], code); put(letter[0] + 0x60, code) }
    }

    private fun asWritten(word: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < word.length) {
            val group = WRITTEN.firstOrNull { word.startsWith(it.first, i) }
            if (group != null) {
                out.append(group.second)
                i += group.first.length
                continue
            }
            out.append(letter(word[i]))
            i++
        }
        return out.toString()
    }

    private fun letter(c: Char): String {
        LETTERS[c]?.let { return it }
        if (c in '가'..'힣') return hangul(c - '가')
        if (c.code < 128) return ""
        // Another accent: the letter without it
        val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0]
        return if (base != c) LETTERS[base].orEmpty() else ""
    }

    private val HANGUL_FIRST = "k k n t t r m p p s s - tc tc tc k t p h".split(' ')
    private val HANGUL_VOWEL = "a e ea e o e eo e o oa oe oe eo o o oe oe eo o e e".split(' ')
    private val HANGUL_LAST = "- k k k n n n t l k m l l l p l m p p t t n t t k t p t".split(' ')

    /** A Hangul sign is one syllable: its place in the table tells its three parts. */
    private fun hangul(index: Int): String =
        (HANGUL_FIRST[index / 588] + HANGUL_VOWEL[index % 588 / 28] + HANGUL_LAST[index % 28]).replace("-", "")

    // ---- English

    /** Words that the rules read wrong and that are in many names. */
    private val ENGLISH_WORDS = hashMapOf(
        "the" to "d", "a" to "", "of" to "ov", "to" to "to", "you" to "eo", "your" to "eor", "one" to "oan", "two" to "to",
        "are" to "ar", "have" to "hav", "eight" to "et", "love" to "lav", "some" to "sam", "come" to "kam", "know" to "no",
        "do" to "do", "what" to "oat", "who" to "ho"
    )

    /** Longer ones first. */
    private val ENGLISH = listOf(
        "tion" to "cn", "tch" to "tc", "dge" to "dc", "igh" to "ae", "sch" to "sk", "ch" to "tc", "sh" to "c", "ph" to "f",
        "th" to "t", "ck" to "k", "qu" to "ko", "gh" to "", "wh" to "o", "ee" to "e", "ea" to "e", "ie" to "e", "ei" to "e",
        "oo" to "o", "ou" to "ao", "ow" to "o", "oa" to "o", "oi" to "oe", "oy" to "oe", "ai" to "e", "ay" to "e", "ey" to "e",
        "au" to "o", "aw" to "o", "ew" to "o", "ue" to "o", "er" to "r", "ir" to "r", "ur" to "r", "ce" to "se", "ci" to "se", "cy" to "se"
    )

    private fun inEnglish(word: String): String {
        ENGLISH_WORDS[word]?.let { return it }
        // Only plain letters have English rules
        if (word.any { it !in 'a'..'z' }) return asWritten(word)
        var text = word
        if (text.startsWith("kn") || text.startsWith("wr")) text = text.substring(1)
        // "my", "sky", "guy": the only vowel is the last y
        if (text.length > 1 && text.endsWith("y") && text.dropLast(1).none { it in "aeio" }) return inEnglish(text.dropLast(1).removeSuffix("u")) + "ae"
        // The e of "side" and "sides" has no sound, and makes the vowel before it long
        val silent = silentE(text)
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            if (i == silent) { i++; continue }
            if (silent >= 0 && i == silent - 2) {
                out.append(when (text[i]) { 'i', 'y' -> "ae"; 'a', 'e' -> "e"; else -> "o" })
                i++
                continue
            }
            val group = ENGLISH.firstOrNull {
                val end = i + it.first.length
                // "er" is one sound in "killers", but not before a vowel ("Shakira")
                text.startsWith(it.first, i) && (silent < 0 || end <= silent) && !(it.second == "r" && end < text.length && text[end] in VOWELS)
            }
            if (group != null) {
                out.append(group.second)
                i += group.first.length
                continue
            }
            when (val c = text[i]) {
                // "punk", "lucky" and "muse", "human"
                'u' -> out.append(if (i + 2 < text.length && text[i + 2] in VOWELS && text[i + 1] !in VOWELS) "o" else "a")
                'j' -> out.append("dc")
                'w' -> out.append("o")
                else -> out.append(LETTERS[c].orEmpty())
            }
            i++
        }
        return out.toString()
    }

    private const val VOWELS = "aeiouy"

    /** The place of the silent e of [word] (vowel, consonant, e, and maybe s), or -1. */
    private fun silentE(word: String): Int {
        val at = if (word.endsWith("es")) word.length - 2 else word.length - 1
        if (at < 2 || word[at] != 'e' || word[at - 1] in VOWELS || word[at - 2] !in VOWELS) return -1
        // "ouse", "eace": two letters are the vowel, and the rule for the pair reads them
        return if (at > 2 && word[at - 3] in VOWELS) -1 else at
    }
}
