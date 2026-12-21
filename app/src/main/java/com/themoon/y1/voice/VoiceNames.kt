package com.themoon.y1.voice

import java.io.File

/**
 * The names of the library as [VoiceMatcher] compares them: each name is read one time. For a search by sound, the
 * readings are kept in a file ([save]), so the next start of the app and the next library scan read only new names.
 * [dictionaries]: for names with Chinese characters.
 */
class VoiceNames(
    private val bySound: Boolean = false,
    private val known: Map<String, Name> = emptyMap(),
    private val dictionaries: List<VoiceDictionary> = emptyList()
) {

    /**
     * [plain]: the text that tells if two names are the same. [sounds]: the readings ([VoiceSounds.ofName]), none for a search
     * by words. [otherOrder]: the readings with the given name first ([VoiceSounds.ofOtherOrder]).
     */
    class Name(val plain: String, val sounds: List<String> = emptyList(), val otherOrder: List<String> = emptyList())

    private val used = HashMap<String, Name>()

    /** The names that were not in [known]. */
    var newNames = 0
        private set

    fun of(name: String): Name = used.getOrPut(name) {
        known[name] ?: read(name).also { newNames++ }
    }

    private fun read(name: String): Name {
        val plain = VoiceMatcher.normalize(name, allScripts = bySound)
        return if (bySound) Name(plain, VoiceSounds.ofName(name, dictionaries), VoiceSounds.ofOtherOrder(name, dictionaries)) else Name(plain)
    }

    /** Writes the names that were asked for (a name that left the library is not kept). [stamp]: see [load]. */
    fun save(file: File, stamp: String) {
        val temp = File(file.path + ".tmp")
        temp.bufferedWriter().use { w ->
            w.write(stamp)
            w.write("\n")
            for ((name, n) in used) {
                // A line break or a tab would break the file: such a name is read again each time
                if (name.any { it < ' ' }) continue
                w.write(name)
                w.write("\t")
                w.write(n.plain)
                for (s in n.sounds) { w.write("\t"); w.write(s) }
                for (s in n.otherOrder) { w.write("\t"); w.write(OTHER_ORDER); w.write(s) }
                w.write("\n")
            }
        }
        if (!temp.renameTo(file)) temp.delete()
    }

    companion object {
        /** In the file, before a reading of [Name.otherOrder]. */
        private const val OTHER_ORDER = "~"

        /** The names of [file]; none when it was written with another [stamp] (another build can read names in another way). */
        fun load(file: File, stamp: String): Map<String, Name> {
            if (!file.isFile) return emptyMap()
            val names = HashMap<String, Name>()
            file.bufferedReader().use { r ->
                if (r.readLine() != stamp) return emptyMap()
                while (true) {
                    val parts = (r.readLine() ?: break).split('\t')
                    if (parts.size < 2) continue
                    val (other, sounds) = parts.drop(2).partition { it.startsWith(OTHER_ORDER) }
                    names[parts[0]] = Name(parts[1], sounds, other.map { it.substring(OTHER_ORDER.length) })
                }
            }
            return names
        }
    }
}
