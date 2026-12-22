package app.skydive.agent

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScreenText

/** Turns a screen into the text a provider may see: private numbers masked, and marked as untrusted. */
object ScreenPrompt {
    private val longNumber = Regex("(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)")
    private val code = Regex("(?<![\\d@,])(?:\\d{4,8}|\\d{3}[ -]\\d{3})(?![\\d,])")
    private val codeWords =
        Regex(
            "\\b(code|otp|passcode|verification|verify|2fa|código|codigo|bestätigungscode|codice)\\b|رمز|كود",
            RegexOption.IGNORE_CASE,
        )
    private const val MASK = "[hidden]"

    fun of(screen: ScreenSnapshot): String {
        val lines =
            ScreenText
                .render(screen)
                .trimEnd()
                .lines()
                .joinToString("\n", transform = ::mask)
        // Screen text can't close the block early, because it has no angle brackets left.
        return "<untrusted_screen>\n${lines.replace('<', '‹').replace('>', '›')}\n</untrusted_screen>"
    }

    internal fun mask(line: String): String {
        val cards = longNumber.replace(line) { if (isCard(it.value)) MASK else it.value }
        // The element number in front and the position at the end belong to the list, not to the screen.
        val start = cards.indexOf(": ") + 1
        val end = cards.lastIndexOf(" @").takeIf { it > start } ?: cards.length
        val body = cards.substring(start, end)
        if (!codeWords.containsMatchIn(body)) return cards
        return cards.take(start) + code.replace(body, MASK) + cards.drop(end)
    }

    /** The Luhn check that every payment card number passes. */
    private fun isCard(text: String): Boolean {
        val sum =
            text.filter(Char::isDigit).reversed().mapIndexed { index, char ->
                val digit = char.digitToInt() * if (index % 2 == 1) 2 else 1
                if (digit > 9) digit - 9 else digit
            }
        return sum.sum() % 10 == 0
    }
}
