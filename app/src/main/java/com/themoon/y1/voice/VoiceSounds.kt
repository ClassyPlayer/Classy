package com.themoon.y1.voice

import java.text.Normalizer

/**
 * One rough sound code for the two sides of a search by sound: the IPA that the model writes ([ofIpa]) and the names
 * of the library ([ofName]). The language of a name is not known, so a name gets two readings: English rules, and "as
 * it is written" (near to Spanish, Polish, German and others). A Cyrillic name is read as Russian, as Ukrainian or as both.
 *
 * The code has three vowels (a, e, o) and the consonants b d f g h k l m n p r s t v, with c for "sh". Sounds that
 * speakers, languages or the model mix are one letter: z is s, "th" is t or d, w and u are o, y and i are e. The
 * short vowel of "the" (ə) is not written. Two equal letters next to each other are one, and there are no spaces,
 * because the model writes none.
 *
 * Cyrillic, Hangul and kana have their own tables. The sound of Chinese characters needs a dictionary
 * ([VoiceDictionary]): with none that knows them, the name has no code.
 */
object VoiceSounds {

    /** The code of the IPA text that the model writes. Marks (length, tone, aspiration) and unknown signs are left out. */
    fun ofIpa(ipa: String): String {
        val out = StringBuilder(ipa.length)
        for (c in ipa) IPA[c]?.let { out.add(it) }
        return out.toString()
    }

    /** The readings of [name] with no doubles: none when it has no sounds that the tables or the [dictionaries] know. */
    fun ofName(name: String, dictionaries: List<VoiceDictionary> = emptyList()): List<String> {
        val words = words(name)
        if (words.any { w -> w.any { VoiceDictionary.isIdeograph(it) } }) return ofCharacters(words.flatMap { scripts(it) }, dictionaries, otherOrder = false)
        val spellings = respelled(words)
        return (spellings.map { code(it, ::asWritten) } + spellings.map { code(it, ::inEnglish) })
            .filter { it.isNotEmpty() }.distinct().take(MAX_READINGS)
    }

    /** The matcher makes an entry of each reading of the artist with each reading of the title. */
    private const val MAX_READINGS = 4

    private fun code(words: List<String>, read: (String) -> String): String {
        val out = StringBuilder()
        for (word in words) out.add(read(word))
        return out.toString()
    }

    /** 米津玄師 has no space, so only a dictionary knows its two parts: the readings with the given name first ("Kenshi Yonezu"). */
    fun ofOtherOrder(name: String, dictionaries: List<VoiceDictionary>): List<String> {
        if (dictionaries.isEmpty()) return emptyList()
        val word = words(name).singleOrNull()?.takeIf { w -> w.any { VoiceDictionary.isIdeograph(it) } } ?: return emptyList()
        return ofCharacters(listOf(word), dictionaries, otherOrder = true)
    }

    /** "花西pentatonic" is two words. */
    private fun scripts(word: String): List<String> {
        val change = (1 until word.length).firstOrNull { (word[it] < LATIN_END) != (word[it - 1] < LATIN_END) } ?: return listOf(word)
        return listOf(word.substring(0, change)) + scripts(word.substring(change))
    }

    /** The readings of each dictionary in turn, because the language of the name is not known: its best one, then its second one. */
    private fun ofCharacters(words: List<String>, dictionaries: List<VoiceDictionary>, otherOrder: Boolean): List<String> {
        val each = dictionaries.map { ofCharacters(words, it, otherOrder) }
        return (0 until (each.maxOfOrNull { it.size } ?: 0)).flatMap { i -> each.mapNotNull { it.getOrNull(i) } }.distinct().take(MAX_CHARACTER_READINGS)
    }

    private fun ofCharacters(words: List<String>, dictionary: VoiceDictionary, otherOrder: Boolean): List<String> {
        val readings = words.map { word ->
            if (word.none { VoiceDictionary.isIdeograph(it) }) listOf(inEnglish(word))
            else dictionary.read(word).mapNotNull { r ->
                if (otherOrder && r.parts.size < 2) null
                else (if (otherOrder) r.parts.reversed() else r.parts).joinToString("") { if (dictionary.japanese) asWritten(it) else Pinyin.code(it) }
            }.distinct().ifEmpty { return emptyList() }
        }
        // The best reading of all words, then another one for one word
        val first = readings.map { it[0] }
        val all = arrayListOf(first)
        for ((i, r) in readings.withIndex()) r.drop(1).mapTo(all) { other -> first.toMutableList().also { it[i] = other } }
        return all.map { parts -> StringBuilder().also { out -> parts.forEach { out.add(it) } }.toString() }.filter { it.isNotEmpty() }.distinct()
    }

    /** The words of [name] in lower case, with no "(…)" and "feat. …" parts. A digit is its English word. */
    private fun words(name: String): List<String> =
        VoiceMatcher.normalize(name, allScripts = true).split(' ').filter { it.isNotEmpty() }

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
            // しょ is one sound ("sho"), not "shi" and "yo"
            if (word[i] in "ゃゅょャュョ" && i > 0 && word[i - 1] in "しちじぢシチジヂ" && out.endsWith("e")) out.setLength(out.length - 1)
            out.append(if (isHangul(word[i])) hangul(word, i) else letter(word[i]))
            i++
        }
        return out.toString()
    }

    private fun letter(c: Char): String {
        LETTERS[c]?.let { return it }
        if (c.code < 128) return ""
        // Another accent: the letter without it
        val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0]
        return if (base != c) LETTERS[base].orEmpty() else ""
    }

    // ---- Cyrillic

    /**
     * [words] as their languages say them, written with letters that have these sounds in [LETTERS]. Ukrainian: щ is
     * "shch" and г is "h", which the model also writes as "g". Russian: the two as in the table, and one more spelling
     * with the weak о as "a" ("молоко" is "malako"). A name with no letter of only one language gets the spellings of both.
     */
    private fun respelled(words: List<String>): List<List<String>> {
        if (words.none { w -> w.any { it in 'Ѐ'..'ӿ' } }) return listOf(words)
        val ukrainian = words.any { w -> w.any { it in "іїєґ" } }
        val russian = words.any { w -> w.any { it in "ыэёъ" } }
        val out = ArrayList<List<String>>()
        if (russian || !ukrainian) {
            val said = words.map { inRussian(it) }
            out.add(said)
            out.add(said.map { withWeakO(it) })
            // Names such as "Лего" and "Диего" keep a hard г
            if (said != words) out.add(words)
        }
        if (ukrainian || !russian) {
            val said = words.map { it.replace("щ", "шч") }
            out.add(said.map { it.replace('г', 'х') })
            if (!russian && ukrainian) out.add(said)
        }
        return out
    }

    /** The г of the ending "-ого", "-его" and of "сегодня" is "v". */
    private fun inRussian(word: String): String = when {
        word.startsWith("сегодн") -> "севодн" + word.substring(6)
        word.endsWith("его") || (word.length > 3 && word.endsWith("ого") && word !in HARD_G) -> word.dropLast(2) + "во"
        else -> word
    }

    private val HARD_G = setOf("много", "немного", "строго", "дорого")

    /** The stress is not known: each о before the last vowel is read as weak. */
    private fun withWeakO(word: String): String {
        val last = word.indexOfLast { it in "аеёиоуыэюя" }
        return if (last <= 0) word else word.substring(0, last).replace('о', 'а') + word.substring(last)
    }

    // ---- Hangul

    private val HANGUL_FIRST = "k k n t t r m p p s s - tc tc tc k t p h".split(' ')
    /** The first consonant after a vowel or after n, l, m, ng. */
    private val HANGUL_VOICED = "g k n d t r m b p s s - dc tc tc k t p h".split(' ')
    private val HANGUL_VOWEL = "a e ea e o e eo e o oa oe oe eo o o oe oe eo o e e".split(' ')
    private val HANGUL_LAST = "- k k k n n n t l k m l l l p l m p p t t n t t k t p -".split(' ')
    /** The last consonant before a block that starts with a vowel: it is said at the start of that block. */
    private val HANGUL_LINKED = "- g k ks n ndc n d r lg lm lb ls lt lp r m b ps s s n dc tc k t p -".split(' ')

    /** The vowels with an i or y sound: before them s is "sh". */
    private val HANGUL_SOFT = setOf(2, 3, 6, 7, 12, 16, 17, 20)

    private fun isHangul(c: Char): Boolean = c in '가'..'힣'

    /** A Hangul sign is one syllable: its place in the table tells its three parts. The signs next to it change its consonants. */
    private fun hangul(word: String, i: Int): String {
        val index = word[i] - '가'
        val before = if (i > 0 && isHangul(word[i - 1])) (word[i - 1] - '가') % 28 else -1
        val next = if (i + 1 < word.length && isHangul(word[i + 1])) word[i + 1] - '가' else -1
        val vowel = index % 588 / 28
        return (hangulFirst(index / 588, vowel, before) + HANGUL_VOWEL[vowel] + hangulLast(index % 28, next)).replace("-", "")
    }

    /** [before]: the last consonant of the sign before, 0 when it has none, -1 at the start of the word. */
    private fun hangulFirst(first: Int, vowel: Int, before: Int): String {
        val sound = if (before > 0) HANGUL_LAST[before] else ""
        return when {
            // ㅅ, ㅆ
            (first == 9 || first == 10) && vowel in HANGUL_SOFT -> "c"
            // ㄴ, ㄹ: "설날" is "seollal", "종로" is "jongno"
            first == 2 && sound == "l" -> "l"
            first == 5 && before > 0 -> if (sound == "l" || before == 4) "l" else "n"
            // ㅎ only makes the consonant before it stronger
            first == 18 && (sound == "k" || sound == "t" || sound == "p") -> ""
            before == 0 || before == 4 || before == 8 || before == 16 || before == 21 -> HANGUL_VOICED[first]
            else -> HANGUL_FIRST[first]
        }
    }

    /** [next]: the place of the next sign in the table, -1 at the end of the word. */
    private fun hangulLast(last: Int, next: Int): String {
        val sound = HANGUL_LAST[last]
        val vowel = if (next < 0) -1 else next % 588 / 28
        return when (if (next < 0) -1 else next / 588) {
            // No first consonant. "같이" is "gachi"
            11 -> when {
                vowel == 20 && last == 7 -> "dc"
                vowel == 20 && last == 25 -> "tc"
                vowel in HANGUL_SOFT && HANGUL_LINKED[last].endsWith("s") -> HANGUL_LINKED[last].dropLast(1) + "c"
                else -> HANGUL_LINKED[last]
            }
            // ㄴ, ㄹ, ㅁ: through the nose ("작년" is "jangnyeon")
            2, 5, 6 -> when {
                last == 4 && next / 588 == 5 -> "l"
                sound == "k" || sound == "t" -> "n"
                sound == "p" -> "m"
                else -> sound
            }
            // ㅈ and ㅎ are one sound: "잊혀진" is "ichyeojin"
            18 -> if (last == 22) "tc" else sound
            else -> sound
        }
    }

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

    /** Of one name with Chinese characters: each one is a key to compare, and a library can have thousands of such names. */
    private const val MAX_CHARACTER_READINGS = 6

    /** The letters of Latin scripts are before this one. */
    private const val LATIN_END = '\u0300'

    /** The place of the silent e of [word] (vowel, consonant, e, and maybe s), or -1. */
    private fun silentE(word: String): Int {
        val at = if (word.endsWith("es")) word.length - 2 else word.length - 1
        if (at < 2 || word[at] != 'e' || word[at - 1] in VOWELS || word[at - 2] !in VOWELS) return -1
        // "ouse", "eace": two letters are the vowel, and the rule for the pair reads them
        return if (at > 2 && word[at - 3] in VOWELS) -1 else at
    }
}
