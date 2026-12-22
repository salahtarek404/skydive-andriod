/*
 * Adapted from PhoneAgent.swift in skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 * Changed: any language is allowed, because Android sets the whole text at once.
 */
package app.skydive.core.commands

object TextRules {
    const val MAX_LENGTH = 4000

    fun error(text: String): String? =
        when {
            text.length > MAX_LENGTH -> "The text is too long."
            text.any { it.isISOControl() && it != '\n' } -> "The text contains control characters."
            else -> null
        }
}
