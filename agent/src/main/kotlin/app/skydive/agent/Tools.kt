package app.skydive.agent

import app.skydive.agent.Shortcuts.SearchIn
import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Point
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScrollDirection
import app.skydive.core.model.SettingsPage
import app.skydive.core.model.UiNode
import app.skydive.core.safety.Picture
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
        /** What this step searches for, or null when it isn't a search. */
        val search: String? = null,
    ) : Step

    data class Say(
        val text: String,
    ) : Step

    data class Ask(
        val question: String,
    ) : Step

    data object Wait : Step

    data class Script(
        val steps: List<ScriptStep>,
    ) : Step

    /** Something the model keeps for later. Older screens are forgotten, its own calls are not. */
    data class Note(
        val text: String,
    ) : Step

    data class Finish(
        val summary: String,
        val worked: Boolean,
        /** Words on the screen that prove it. */
        val evidence: String,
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
            tool(
                "tap_point",
                "Tap a spot in the picture of the screen. Only when a picture was sent and no listed element fits. " +
                    "The owner is asked first.",
                "x" to integer("Across the picture, from 0 at the left to 1000 at the right."),
                "y" to integer("Down the picture, from 0 at the top to 1000 at the bottom."),
            ),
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
            tool(
                "search_in",
                "Open the results of a search straight away. The quickest way to search in these apps.",
                "place" to choice(SearchIn.entries.map { it.name.lowercase() }),
                "query" to string("What to search for."),
            ),
            tool(
                "open_chat",
                "Open the WhatsApp chat with a person, found in the phone's contacts. Sends nothing.",
                "person" to string("The person's name as the owner said it."),
            ),
            tool(
                "show_directions",
                "Show the way from here to a place in Google Maps.",
                "destination" to string("The place, as the owner would say it, or an address."),
            ),
            tool(
                "open_settings",
                "Open a page of the phone's settings.",
                "page" to choice(SettingsPage.entries.map { it.name.lowercase() }),
            ),
            tool(
                "set_timer",
                "Start a countdown in the clock app. For 5 minutes, use minutes 5 and seconds 0.",
                "minutes" to integer("Whole minutes. An hour and a half is 90."),
                "seconds" to integer("Seconds on top of the minutes."),
            ),
            tool(
                "set_alarm",
                "Set an alarm in the clock app.",
                "hour" to integer("The hour on the 24-hour clock, 0 to 23."),
                "minute" to integer("The minute, 0 to 59."),
            ),
            tool(
                "run_steps",
                "Do several steps in a row without waiting to see each screen. Only for steps you are sure of. " +
                    "It stops at the first step whose element isn't there, and then you get the screen.",
                "steps" to steps(),
            ),
            tool(
                "note",
                "Keep something you will need later, such as an address, a price or what a message said. " +
                    "Screens you have left are forgotten.",
                "text" to string("What to remember, with the names and numbers."),
            ),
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
                "worked" to field("boolean", "True only if the newest screen shows that the whole task is done."),
                "evidence" to
                    string(
                        "Words copied exactly from one element of the newest screen that are there only because the " +
                            "task worked, such as the travel time of a route. Empty if it didn't work.",
                    ),
                "summary" to
                    string(
                        "What to tell the owner. If they asked you to find, compare, read or summarise something, " +
                            "the whole answer in short lines. Otherwise one sentence on what was done, or what " +
                            "stopped you.",
                    ),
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

    private fun steps() =
        buildJsonObject {
            put("type", "array")
            put("description", "Up to $MAX_STEPS steps, in order.")
            putJsonObject("items") {
                put("type", "object")
                putJsonObject("properties") {
                    put("action", choice(ScriptStep.Does.entries.map { it.name.lowercase() }))
                    put(
                        "target",
                        string(
                            "The exact words on the button or field to use, or the app's name for open_app. " +
                                "Empty for scrolling, back, or the only text field.",
                        ),
                    )
                    put("text", string("What to type, for type and search. Otherwise empty."))
                }
                put("required", JsonArray(listOf("action", "target", "text").map(::JsonPrimitive)))
                put("additionalProperties", false)
            }
        }

    const val MAX_STEPS = 16

    private fun choice(values: List<String>) =
        buildJsonObject {
            put("type", "string")
            put("enum", JsonArray(values.map(::JsonPrimitive)))
        }
}

/** Checks a call and turns it into a [Step]. The safety gate still reviews every action after this. */
class ToolParser(
    private val people: People = People(null),
    /** Installed apps with names like one that wasn't found. */
    private val similarApps: (name: String) -> List<String> = { emptyList() },
    private val findApp: (name: String) -> String?,
) {
    private class Bad(
        override val message: String,
    ) : Exception(message)

    fun parse(
        call: ToolCall,
        screen: ScreenSnapshot,
        picture: Picture? = null,
    ): Step =
        try {
            if (call.name == "tap_point") tapPoint(call, picture) else read(call, screen)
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
                    text(call, "text").takeIf { flag(call, "press_enter") },
                )
            "press_enter" -> node(call, screen).let { Step.Act(PhoneAction.Submit(it.id), search = it.text) }
            "scroll" -> Step.Act(PhoneAction.Scroll(choice(call, "direction", ScrollDirection.entries)))
            "global_action" -> Step.Act(PhoneAction.Global(choice(call, "key", GlobalKey.entries)))
            "open_app" -> Step.Act(PhoneAction.OpenApp(app(text(call, "name"))))
            "search_in" -> {
                val query = words(call, "query")
                Step.Act(Shortcuts.search(choice(call, "place", SearchIn.entries), query), search = query)
            }
            "open_chat" -> Step.Act(chat(words(call, "person")))
            "show_directions" -> Step.Act(Shortcuts.directions(words(call, "destination")))
            "open_settings" -> Step.Act(PhoneAction.OpenSettings(choice(call, "page", SettingsPage.entries)))
            "set_timer" -> Step.Act(PhoneAction.SetTimer(seconds(call)))
            "set_alarm" -> Step.Act(PhoneAction.SetAlarm(number(call, "hour"), number(call, "minute")))
            "run_steps" -> Step.Script(script(call))
            "note" -> Step.Note(words(call, "text"))
            "wait" -> Step.Wait
            "say" -> Step.Say(text(call, "text"))
            "ask_user" -> Step.Ask(text(call, "question"))
            "finish" -> Step.Finish(text(call, "summary"), flag(call, "worked"), optional(call, "evidence"))
            else -> throw Bad("There is no tool called ${call.name.take(MAX_NAME)}.")
        }

    private fun script(call: ToolCall): List<ScriptStep> {
        val given = call.input["steps"] as? JsonArray ?: throw Bad("steps must be a list.")
        if (given.size !in 1..Tools.MAX_STEPS) throw Bad("Send 1 to ${Tools.MAX_STEPS} steps.")
        return given.map { item ->
            val fields = item as? JsonObject ?: JsonObject(emptyMap())
            val step = ToolCall(call.id, call.name, fields)
            val does = choice(step, "action", ScriptStep.Does.entries)
            ScriptStep(does, optional(step, "target"), optional(step, "text"))
        }
    }

    private fun tapPoint(
        call: ToolCall,
        picture: Picture?,
    ): Step {
        if (picture == null) throw Bad("No picture was sent for this screen. Use the listed elements.")
        val x = number(call, "x")
        val y = number(call, "y")
        if (x !in 0..SCALE || y !in 0..SCALE) throw Bad("x and y go from 0 to $SCALE.")
        return Step.Act(PhoneAction.TapPoint(Point(x * picture.width / SCALE, y * picture.height / SCALE)))
    }

    private fun node(
        call: ToolCall,
        screen: ScreenSnapshot,
    ): UiNode {
        val index = number(call, "node")
        return screen.nodes.getOrNull(index) ?: throw Bad("There is no element $index on this screen.")
    }

    private fun number(
        call: ToolCall,
        field: String,
    ): Int =
        (call.input[field] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: throw Bad("$field must be a whole number.")

    private fun seconds(call: ToolCall): Int {
        val minutes = number(call, "minutes")
        val seconds = number(call, "seconds")
        if (minutes !in 0..DAY_MINUTES || seconds !in 0..DAY_MINUTES) throw Bad("A timer can't be that long.")
        return minutes * MINUTE + seconds
    }

    private fun words(
        call: ToolCall,
        field: String,
    ) = text(call, field).trim().ifEmpty { throw Bad("$field can't be empty.") }

    private fun optional(
        call: ToolCall,
        field: String,
    ) = (call.input[field] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()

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

    private fun chat(name: String): PhoneAction =
        when (val found = people.find(name)) {
            is People.Found.One -> PhoneAction.OpenChat(found.person.contact, found.person.name)
            is People.Found.Unsure ->
                throw Bad(
                    "No chat was opened. These contacts are close: ${found.names.joinToString()}. " +
                        "Ask the owner which one, unless the task already says.",
                )
            People.Found.None ->
                throw Bad("No contact has that name. Try once with another likely spelling or alphabet. $BY_HAND")
            People.Found.Unknown -> throw Bad("Contacts can't be looked up on this phone. $BY_HAND")
        }

    private fun app(name: String) =
        findApp(name) ?: run {
            val near = similarApps(name)
            val hint = if (near.isEmpty()) "" else " Close names: ${near.joinToString()}."
            throw Bad(
                "No single installed app matches “${name.take(MAX_NAME)}”.$hint It may be missing or turned off. " +
                    "Don't look for it on the home screen. If none of the close names is it, finish now and say so.",
            )
        }

    private companion object {
        const val MAX_NAME = 40
        const val BY_HAND =
            "To look by hand, open WhatsApp, go back until the list of chats shows, tap its search box, type only " +
                "the name without Enter, and tap the person in the results."
        const val SCALE = 1000
        const val MINUTE = 60
        const val DAY_MINUTES = 24 * 60
    }
}
