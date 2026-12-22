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
        words.forEachIndexed { start, word ->
            byFirstWord[word].orEmpty().forEach { phrase ->
                if (words.size - start >= phrase.size && words.subList(start, start + phrase.size) == phrase) {
                    return phrase.joinToString(" ")
                }
            }
        }
        return null
    }

    fun findIn(text: String): String? = findIn(Words.of(text))
}
