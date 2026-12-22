package app.skydive.core.safety

import java.text.Normalizer

/** Splits labels into plain words, so matching ignores case, accents and punctuation. */
internal object Words {
    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val camelCase = Regex("(?<=[a-z0-9])(?=[A-Z])")
    private const val ARABIC_STRETCH = "\u0640"

    fun of(text: String): List<String> =
        Normalizer
            // NFKD turns full-width and styled letters into plain ones.
            .normalize(text, Normalizer.Form.NFKD)
            .replace(marks, "")
            .replace(ARABIC_STRETCH, "")
            .filterNot { it.category == CharCategory.FORMAT }
            .lowercase()
            .split(separators)
            .filter { it.isNotEmpty() }

    /** "And", "to", "with", "the" and the like, which Arabic writes as part of the next word. */
    private val arabicPrefixes =
        listOf("و", "ف", "ب", "ك", "ل", "ال", "وال", "فال", "بال", "كال", "لل", "ولل", "وب", "ول", "ا")

    /** "It", "them" and the like, which Arabic writes as part of the word before. */
    private val arabicSuffixes = listOf("ه", "ها", "هم", "ك")
    private const val SHORTEST_STEM = 3

    /** [word] itself, and for Arabic what is left when such a part is taken off. */
    fun forms(word: String): List<String> {
        if (word.first() !in '\u0621'..'\u064A') return listOf(word)
        val starts = listOf(word) + arabicPrefixes.filter(word::startsWith).map(word::removePrefix)
        val stems =
            starts + starts.flatMap { start -> arabicSuffixes.filter(start::endsWith).map(start::removeSuffix) }
        // Taking a part off a very short word would leave nothing to recognise.
        return stems.filter { it == word || it.length >= SHORTEST_STEM }.distinct()
    }

    /** Words of a resource name such as `btnSendMessage` or `compose_send_button`. */
    fun ofResource(name: String): List<String> = of(name.substringAfterLast('/').replace(camelCase, "_"))
}

/** A set of words and phrases to look for in labels. */
internal class Phrases(
    phrases: Collection<String>,
) {
    private val byFirstWord: Map<String, List<List<String>>> =
        phrases.map(Words::of).filter { it.isNotEmpty() }.groupBy { it.first() }

    fun findIn(words: List<String>): String? {
        val forms = words.map(Words::forms)
        forms.forEachIndexed { start, first ->
            first.flatMap { byFirstWord[it].orEmpty() }.forEach { phrase ->
                val fits = words.size - start >= phrase.size && phrase.indices.all { phrase[it] in forms[start + it] }
                if (fits) return phrase.joinToString(" ")
            }
        }
        return null
    }

    fun findIn(text: String): String? = findIn(Words.of(text))
}
