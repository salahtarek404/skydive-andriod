package app.skydive.agent

import app.skydive.core.model.ScreenSnapshot
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** One line for each thing asked for and done. What was typed, said or noted is only counted, never copied. */
internal object StepLog {
    private val PLAIN = setOf("direction", "key", "press_enter", "worked", "name", "x", "y")
    private val ANSWERS = setOf("ask_user", "finish")
    private const val MAX = 120

    fun asked(
        call: ToolCall,
        screen: ScreenSnapshot,
    ): String {
        val args =
            call.input.entries.joinToString(" ") { (key, value) ->
                val plain = (value as? JsonPrimitive)?.content
                when {
                    key == "node" -> "node=${element((value as? JsonPrimitive)?.intOrNull, screen)}"
                    key in PLAIN -> "$key=$plain"
                    plain != null -> "$key=(${plain.length} characters)"
                    else -> key
                }
            }
        return "${call.name} $args".trim()
    }

    fun came(
        call: ToolCall,
        result: String,
    ) = "  -> " + if (call.name in ANSWERS) "(${result.length} characters)" else result.take(MAX)

    private fun element(
        index: Int?,
        screen: ScreenSnapshot,
    ): String {
        val node = screen.nodes.firstOrNull { it.id.index == index } ?: return "$index"
        return "$index ${node.role} “${node.label.take(MAX / 3)}”"
    }
}
