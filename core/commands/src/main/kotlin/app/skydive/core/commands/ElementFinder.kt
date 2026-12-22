/*
 * Extends LabelAgent from GlideAgent.swift in skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 */
package app.skydive.core.commands

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode

/** Finds the one element a typed command means. Never guesses between several. */
object ElementFinder {
    sealed interface Match {
        data class One(
            val node: UiNode,
        ) : Match

        data class Several(
            val count: Int,
        ) : Match

        data object None : Match
    }

    fun byLabel(
        screen: ScreenSnapshot,
        label: String,
    ): Match {
        val exact = screen.nodes.filter { node -> node.labels.any { it.trim().equals(label, ignoreCase = true) } }
        val found =
            exact.ifEmpty {
                screen.nodes.filter { n ->
                    n.labels.any { it.contains(label, ignoreCase = true) }
                }
            }
        // A label and the button around it press the same thing.
        return pick(found.distinctBy { (screen.clickTarget(it) ?: it).id })
    }

    /** The field with the cursor, or the only field on the screen. */
    fun textField(screen: ScreenSnapshot): Match {
        val fields = screen.nodes.filter { it.editable }
        return fields.singleOrNull { it.focused }?.let(Match::One) ?: pick(fields)
    }

    private fun pick(found: List<UiNode>): Match =
        when (found.size) {
            0 -> Match.None
            1 -> Match.One(found.first())
            else -> Match.Several(found.size)
        }
}
