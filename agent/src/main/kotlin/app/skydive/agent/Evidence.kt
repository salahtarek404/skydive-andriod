package app.skydive.agent

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.safety.SearchWords

/** Checks the words that a model gives as proof against what is really on the screen. */
internal object Evidence {
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    fun isOn(
        screen: ScreenSnapshot,
        quote: String,
    ): Boolean {
        val wanted = plain(quote)
        if (wanted.isBlank()) return false
        // What was typed in a search box only shows what was asked for, not that anything was found.
        val nodes = screen.nodes.filterNot { it.editable && (it.searchKey || SearchWords.matches(it)) }
        val shown = nodes.joinToString(" ") { "${it.text} ${it.description} ${it.childText}" }
        return wanted in plain(shown)
    }

    /** Lower case words with one space around each, so that only whole words match. */
    private fun plain(text: String) =
        " ${text.lowercase().split(separators).filter(String::isNotEmpty).joinToString(" ")} "
}
