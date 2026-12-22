package app.skydive.agent

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode

/**
 * One step of several that a model sends together, for screens it hasn't seen yet. It names its element by
 * words, and each step is still checked and asked about like any other action.
 */
data class ScriptStep(
    val does: Does,
    /** The words on the element, or the app's name. */
    val target: String = "",
    val text: String = "",
) {
    enum class Does { TAP, TYPE, SEARCH, OPEN_APP, SCROLL_DOWN, SCROLL_UP, BACK }

    val needsElement get() = does == Does.TAP || does == Does.TYPE || does == Does.SEARCH

    /** The one element that fits, or null when none or several do. A guess between two could be the wrong one. */
    fun find(screen: ScreenSnapshot): UiNode? {
        val typing = does != Does.TAP
        val usable =
            screen.nodes.filter {
                it.enabled &&
                    !it.secret &&
                    if (typing) it.editable else it.clickable || it.longClickable || it.checkable
            }
        if (typing && target.isBlank()) return usable.singleOrNull()
        val wanted = target.trim()
        if (wanted.isEmpty()) return null
        val exact = usable.filter { node -> node.labels.any { it.trim().equals(wanted, ignoreCase = true) } }
        if (exact.isNotEmpty()) return exact.singleOrNull()
        return usable.singleOrNull { node -> node.labels.any { it.contains(wanted, ignoreCase = true) } }
    }
}
