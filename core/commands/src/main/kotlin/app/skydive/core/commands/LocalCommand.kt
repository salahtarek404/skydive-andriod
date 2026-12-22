/*
 * Extends GlideCommand.local and LabelAgent.label from GlideAgent.swift in skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0), with command
 * phrases from FastPath.kt in Diva (Copyright (c) 2026 Vaardan Chennupati, MIT).
 */
package app.skydive.core.commands

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.ScrollDirection

/** A typed command that needs no model. */
sealed interface LocalCommand {
    data class OpenApp(
        val name: String,
    ) : LocalCommand

    data class Tap(
        val label: String,
    ) : LocalCommand

    data class Type(
        val text: String,
    ) : LocalCommand

    data class Scroll(
        val direction: ScrollDirection,
    ) : LocalCommand

    data class Press(
        val key: GlobalKey,
    ) : LocalCommand

    companion object {
        private val keys =
            mapOf(
                "back" to GlobalKey.BACK,
                "go back" to GlobalKey.BACK,
                "home" to GlobalKey.HOME,
                "go home" to GlobalKey.HOME,
                "recents" to GlobalKey.RECENTS,
                "recent apps" to GlobalKey.RECENTS,
                "notifications" to GlobalKey.NOTIFICATIONS,
                "quick settings" to GlobalKey.QUICK_SETTINGS,
            )

        fun parse(command: String): LocalCommand? {
            val raw = command.trim()
            // Typed text keeps its case and punctuation. Everything else is a phrase.
            raw.after("type ")?.let { return if (TextRules.error(it) == null) Type(it) else null }
            val phrase = raw.trimEnd('.', '!', '?').trim()
            keys[phrase.lowercase()]?.let { return Press(it) }
            phrase.after("scroll ")?.let { word ->
                return ScrollDirection.entries.firstOrNull { it.name.equals(word, ignoreCase = true) }?.let(::Scroll)
            }
            phrase.after("tap ")?.let { return Tap(it) }
            phrase.after("open ")?.let { return OpenApp(it) }
            return null
        }

        private fun String.after(prefix: String): String? =
            if (startsWith(prefix, ignoreCase = true)) drop(prefix.length).trim().ifEmpty { null } else null
    }
}
