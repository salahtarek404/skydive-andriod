package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import app.skydive.core.safety.SearchWords

/**
 * One request sends a message at most once to a person. After a send, the model can't type it again or offer
 * another one there, even if it didn't notice that the first one went out.
 */
internal class SentOnce {
    private data class Field(
        val hint: String,
        val resourceName: String,
    )

    private data class Sent(
        val app: String,
        val chat: Long?,
        val field: Field,
        val words: String,
    )

    private val sent = mutableListOf<Sent>()

    /** The contact whose chat was opened last, or null when it was found by hand. */
    var chat: Long? = null

    /** Call after an approved step worked. Unsent words that were on [before] count as sent. */
    fun approved(before: ScreenSnapshot) {
        drafts(before).mapTo(sent) { Sent(before.packageName, chat, fieldOf(it), plain(it.text)) }
    }

    /** True when typing this would start the same message, or a second one below the first. */
    fun repeatsTyping(
        action: PhoneAction.TypeText,
        screen: ScreenSnapshot,
    ): Boolean {
        val node = screen.node(action.target) ?: return false
        return !SearchWords.matches(node) && repeats(fieldOf(node), action.text, screen)
    }

    /** True when a risky step on [screen] would send the same message, or a second one below the first. */
    fun repeatsSending(screen: ScreenSnapshot) = drafts(screen).any { repeats(fieldOf(it), it.text, screen) }

    private fun repeats(
        field: Field,
        text: String,
        screen: ScreenSnapshot,
    ) = here(screen).any { it.words == plain(text) || (it.field == field && shows(screen, it.words)) }

    /** True when a message sent here can be seen on the screen, outside the box it was typed in. */
    fun visible(screen: ScreenSnapshot) = here(screen).any { shows(screen, it.words) }

    /** A chat found by hand could be anyone's, so it counts as the same one. */
    private fun here(screen: ScreenSnapshot) =
        sent.filter { it.app == screen.packageName && (it.chat == chat || it.chat == null || chat == null) }

    private fun shows(
        screen: ScreenSnapshot,
        words: String,
    ) = screen.nodes.any { node -> !node.editable && node.labels.any { " $words " in " ${plain(it)} " } }

    private fun drafts(screen: ScreenSnapshot) =
        screen.nodes.filter { it.editable && plain(it.text).isNotEmpty() && !SearchWords.matches(it) }

    private fun fieldOf(node: UiNode) = Field(node.hint, node.resourceName)

    private fun plain(text: String) =
        text
            .lowercase()
            .split(separators)
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    private companion object {
        val separators = Regex("[\\s\\p{Punct}]+")
    }
}
