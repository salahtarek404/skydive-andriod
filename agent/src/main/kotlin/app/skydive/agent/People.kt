package app.skydive.agent

import java.text.Normalizer

/** Someone with a WhatsApp chat. [contact] is their row in the phone's contacts. */
data class Person(
    val contact: Long,
    val name: String,
)

/**
 * Finds a person by a spoken name. The list stays on the phone: only the few names that fit are ever told to
 * the model. A name that is merely close is never chosen, because a message could reach the wrong person.
 *
 * @param known null when the owner hasn't allowed looking at contacts
 */
class People(
    private val known: List<Person>?,
) {
    sealed interface Found {
        data class One(
            val person: Person,
        ) : Found

        data class Unsure(
            val names: List<String>,
        ) : Found

        data object None : Found

        /** Nothing can be looked up. */
        data object Unknown : Found
    }

    fun find(name: String): Found {
        if (known.isNullOrEmpty()) return Found.Unknown
        val wanted = words(name)
        if (wanted.isEmpty()) return Found.None
        val exact = known.filter { words(it.name) == wanted }
        val partial = known.filter { words(it.name).containsAll(wanted) }
        val sure = exact.ifEmpty { partial }
        if (sure.size == 1) return Found.One(sure.single())
        val names = sure.ifEmpty { known.filter { sounds(wanted, words(it.name)) } }.map { it.name }
        return if (names.isEmpty()) Found.None else Found.Unsure(names.take(MAX_NAMES))
    }

    /** True when every wanted word is nearly one of [words], as with a misheard name. */
    private fun sounds(
        wanted: List<String>,
        words: List<String>,
    ) = wanted.all { word -> words.any { it.startsWith(word) || distance(word, it) <= word.length / LETTERS_PER_SLIP } }

    /** The number of letters to change, add or drop to turn [a] into [b]. */
    private fun distance(
        a: String,
        b: String,
    ): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) {
                val swap = row[j] + if (a[i] == b[j]) 0 else 1
                next[j + 1] = minOf(swap, row[j + 1] + 1, next[j] + 1)
            }
            row = next
        }
        return row[b.length]
    }

    private fun words(text: String) =
        Normalizer
            .normalize(text, Normalizer.Form.NFKD)
            .replace(marks, "")
            .lowercase()
            .split(separators)
            .filter { it.isNotEmpty() }

    private companion object {
        val marks = Regex("\\p{M}+")
        val separators = Regex("[^\\p{L}\\p{N}]+")
        const val MAX_NAMES = 5
        const val LETTERS_PER_SLIP = 3
    }
}
