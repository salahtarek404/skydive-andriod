package app.skydive.core.safety

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A real app's screen, kept to test the safety rules against. Personal words are removed before it leaves the
 * phone: what stays are short names of things that can be pressed, without digits, and words the rules look for.
 */
@Serializable
data class ScreenRecording(
    val screen: ScreenSnapshot,
    /** Elements that must be asked about before they are tapped. Filled in when the recording becomes a test. */
    @SerialName("asks") val asks: List<Int> = emptyList(),
    /** Elements that must be tapped without a question. */
    @SerialName("free") val free: List<Int> = emptyList(),
) {
    fun encode(): String = format.encodeToString(this)

    companion object {
        private const val SHORT = 24
        private const val HIDDEN = "…"
        private val format =
            Json {
                prettyPrint = true
                encodeDefaults = true
            }

        fun decode(text: String): ScreenRecording = format.decodeFromString(text)

        fun of(screen: ScreenSnapshot) = ScreenRecording(screen.copy(nodes = screen.nodes.map(::scrub)))

        private fun scrub(node: UiNode): UiNode {
            val pressable = node.clickable || node.longClickable
            return node.copy(
                // What a field holds is what the owner typed.
                text = if (node.editable) "" else keep(node.text, pressable),
                description = keep(node.description, pressable),
                hint = keep(node.hint, node.editable),
                // The words inside a row are mostly names and messages.
                childText = keep(node.childText, false),
            )
        }

        private fun keep(
            words: String,
            isName: Boolean,
        ): String =
            when {
                words.isBlank() -> ""
                isName && words.length <= SHORT && words.none(Char::isDigit) -> words
                // Elsewhere only the word that matters to the rules survives.
                else -> RiskWords.find(words) ?: HIDDEN
            }
    }
}
