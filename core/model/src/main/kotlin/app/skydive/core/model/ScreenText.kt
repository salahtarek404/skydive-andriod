package app.skydive.core.model

/** Turns a snapshot into the short numbered list the model reads. */
object ScreenText {
    private const val MAX_TEXT = 90
    private const val MAX_HINT = 40

    fun render(screen: ScreenSnapshot): String =
        buildString {
            append("app=").append(screen.packageName).append('\n')
            screen.nodes.forEach { append(line(it)).append('\n') }
            if (screen.truncated) append("(more elements not listed)\n")
        }

    fun line(node: UiNode): String =
        buildString {
            append(node.id.index).append(": ").append(node.role.name.lowercase())
            when {
                node.secret -> append(" (private field, contents hidden)")
                node.text.isNotBlank() -> append(quote(node.text, MAX_TEXT))
            }
            if (node.description.isNotBlank() && node.description != node.text) {
                append(" (").append(clean(node.description, MAX_TEXT)).append(')')
            }
            if (node.hint.isNotBlank() && node.hint != node.text) append(" hint").append(quote(node.hint, MAX_HINT))
            if (node.label.isBlank() && node.resourceName.isNotBlank()) append(" #").append(node.resourceName)
            if (node.childText.isNotBlank() && node.childText != node.text && node.childText != node.description) {
                append(quote(node.childText, MAX_TEXT))
            }
            val flags = flags(node)
            if (flags.isNotEmpty()) append(" [").append(flags.joinToString(",")).append(']')
            append(" @").append(node.bounds.center.x).append(',').append(node.bounds.center.y)
        }

    private fun flags(node: UiNode): List<String> =
        buildList {
            if (node.clickable) add("tap")
            if (node.longClickable) add("hold")
            if (node.editable && !node.secret) add("type")
            if (node.scrollable) add("scroll")
            if (node.checkable) add(if (node.checked) "on" else "off")
            if (node.selected) add("selected")
            if (node.focused) add("focused")
            if (!node.enabled) add("disabled")
        }

    private fun quote(
        text: String,
        limit: Int,
    ) = " \"" + clean(text, limit) + "\""

    /** Keeps each element on one line, so screen text can't pose as another element. */
    private fun clean(
        text: String,
        limit: Int,
    ) = text
        .replace(Regex("[\\s\\p{Cntrl}]+"), " ")
        .replace('"', '\'')
        .trim()
        .take(limit)
}
