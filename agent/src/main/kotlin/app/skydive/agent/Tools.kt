package app.skydive.agent

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScrollDirection
import app.skydive.core.model.UiNode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What a checked tool call means. */
sealed interface Step {
    data class Act(
        val action: PhoneAction,
        /** Press Enter in the same field right after typing. The gate reviews that as its own action. */
        val thenEnter: Boolean = false,
    ) : Step

    data class Say(
        val text: String,
    ) : Step

    data class Ask(
        val question: String,
    ) : Step

    data object Wait : Step

    data class Finish(
        val summary: String,
    ) : Step

    /** The call can't be used. [reason] goes back to the model. */
    data class Invalid(
        val reason: String,
    ) : Step
}

/** The tools the model may call, with JSON schemas any provider can use. */
object Tools {
    class Tool internal constructor(
        val name: String,
        val description: String,
        val schema: JsonObject,
    )

    private const val NODE = "The number of an element on the newest screen."

    val all: List<Tool> =
        listOf(
            tool("tap_node", "Tap an element.", "node" to integer(NODE)),
            tool("long_press_node", "Press and hold an element.", "node" to integer(NODE)),
            tool(
                "type_text",
                "Replace the contents of a text field.",
                "node" to integer(NODE),
                "text" to string("The whole text the field should hold."),
                "press_enter" to field("boolean", "True to press Enter right after, such as to run a search."),
            ),
            tool("press_enter", "Press search, go or enter in a text field.", "node" to integer(NODE)),
            tool(
                "scroll",
                "Scroll the main list to show more in the given direction.",
                "direction" to choice(ScrollDirection.entries.map { it.name.lowercase() }),
            ),
            tool(
                "global_action",
                "Press a system button.",
                "key" to choice(GlobalKey.entries.map { it.name.lowercase() }),
            ),
            tool("open_app", "Open an installed app.", "name" to string("The app's name as the user sees it.")),
            tool("wait", "Wait a moment for the screen to change, for example while an ad or a page loads."),
            tool("say", "Tell the user something short while you keep working.", "text" to string("What to say.")),
            tool(
                "ask_user",
                "Ask the user a question and wait for the answer.",
                "question" to string("One short question."),
            ),
            tool(
                "finish",
                "End the task, whether it worked or not.",
                "summary" to string("One sentence on what was done, or what stopped you."),
            ),
        )

    private fun tool(
        name: String,
        description: String,
        vararg fields: Pair<String, JsonObject>,
    ) = Tool(
        name,
        description,
        buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { fields.forEach { (field, schema) -> put(field, schema) } }
            put("required", JsonArray(fields.map { JsonPrimitive(it.first) }))
            put("additionalProperties", false)
        },
    )

    private fun integer(description: String) = field("integer", description)

    private fun string(description: String) = field("string", description)

    private fun field(
        type: String,
        description: String,
    ) = buildJsonObject {
        put("type", type)
        put("description", description)
    }

    private fun choice(values: List<String>) =
        buildJsonObject {
            put("type", "string")
            put("enum", JsonArray(values.map(::JsonPrimitive)))
        }
}

/** Checks a call and turns it into a [Step]. The safety gate still reviews every action after this. */
class ToolParser(
    private val findApp: (name: String) -> String?,
) {
    private class Bad(
        override val message: String,
    ) : Exception(message)

    fun parse(
        call: ToolCall,
        screen: ScreenSnapshot,
    ): Step =
        try {
            read(call, screen)
        } catch (bad: Bad) {
            Step.Invalid(bad.message)
        }

    private fun read(
        call: ToolCall,
        screen: ScreenSnapshot,
    ): Step =
        when (call.name) {
            "tap_node" -> Step.Act(PhoneAction.Tap(node(call, screen).id))
            "long_press_node" -> Step.Act(PhoneAction.LongPress(node(call, screen).id))
            "type_text" ->
                Step.Act(
                    PhoneAction.TypeText(node(call, screen).id, text(call, "text")),
                    flag(call, "press_enter"),
                )
            "press_enter" -> Step.Act(PhoneAction.Submit(node(call, screen).id))
            "scroll" -> Step.Act(PhoneAction.Scroll(choice(call, "direction", ScrollDirection.entries)))
            "global_action" -> Step.Act(PhoneAction.Global(choice(call, "key", GlobalKey.entries)))
            "open_app" -> Step.Act(PhoneAction.OpenApp(app(text(call, "name"))))
            "wait" -> Step.Wait
            "say" -> Step.Say(text(call, "text"))
            "ask_user" -> Step.Ask(text(call, "question"))
            "finish" -> Step.Finish(text(call, "summary"))
            else -> throw Bad("There is no tool called ${call.name.take(MAX_NAME)}.")
        }

    private fun node(
        call: ToolCall,
        screen: ScreenSnapshot,
    ): UiNode {
        val index = (call.input["node"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        return screen.nodes.getOrNull(index ?: throw Bad("node must be a number."))
            ?: throw Bad("There is no element $index on this screen.")
    }

    private fun text(
        call: ToolCall,
        field: String,
    ): String =
        (call.input[field] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?: throw Bad("$field must be text.")

    private fun flag(
        call: ToolCall,
        field: String,
    ) = (call.input[field] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: false

    private fun <T : Enum<T>> choice(
        call: ToolCall,
        field: String,
        values: List<T>,
    ): T {
        val wanted = text(call, field)
        return values.firstOrNull { it.name.equals(wanted, ignoreCase = true) } ?: throw Bad("$field can't be that.")
    }

    private fun app(name: String) =
        findApp(name) ?: throw Bad("No single installed app matches “${name.take(MAX_NAME)}”.")

    private companion object {
        const val MAX_NAME = 40
    }
}
