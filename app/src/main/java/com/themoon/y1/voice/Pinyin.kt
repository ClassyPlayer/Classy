package com.themoon.y1.voice

/** The sound code ([VoiceSounds]) of pinyin with no tones. Its letters are not the sounds that the model writes: "b" is [p], "x" is [ɕ]. */
internal object Pinyin {

    /** Longer ones first. The model hears no difference between the sounds with and without a breath ("b" and "p"). */
    private val INITIALS = listOf(
        "zh" to "tc", "ch" to "tc", "sh" to "c", "b" to "p", "p" to "p", "m" to "m", "f" to "f", "d" to "t", "t" to "t", "n" to "n",
        "l" to "l", "g" to "k", "k" to "k", "h" to "h", "j" to "tc", "q" to "tc", "x" to "c", "r" to "r", "z" to "ts", "c" to "ts", "s" to "s"
    )

    private val FINALS = HashMap<String, String>().apply {
        val list = "a a o o e o ai ae ei e ao ao ou o an an en n ang an eng on ong on er ar " +
            "i e ia ea ie e iao eao iu eo ian en in en iang ean ing en iong eon " +
            "u o ua oa uo o uai oae ui oe uan oan un on uang oan v e ve e van en vn en ue e " +
            "ya ea ye e yao eao you eo yan en yin en yang ean ying en yong eon yo eo yi e yu e yue e yuan en yun en " +
            "wu o wa oa wo o wai oae wei oe wan oan wen on wang oan weng on"
        list.split(' ').chunked(2).forEach { (final, code) -> put(final, code) }
    }

    /** The code of [syllables] with spaces between them. */
    fun code(syllables: String): String = syllables.split(' ').joinToString("") { s ->
        FINALS[s] ?: run {
            val initial = INITIALS.firstOrNull { s.startsWith(it.first) }
            var final = s.substring(initial?.first?.length ?: 0)
            // "juan" is "jüan"
            if (initial != null && initial.first in JQX && final.startsWith("u")) final = "v" + final.substring(1)
            initial?.second.orEmpty() + FINALS[final].orEmpty()
        }
    }

    private val JQX = listOf("j", "q", "x")
}
