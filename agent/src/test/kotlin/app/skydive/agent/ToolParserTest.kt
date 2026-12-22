package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScrollDirection
import app.skydive.core.safety.testing.FakePhone
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolParserTest {
    private val parser = ToolParser { if (it == "Maps") "com.example.maps" else null }

    private suspend fun parse(
        name: String,
        input: String,
    ): Step {
        val screen = (FakePhone().read() as Reading.Screen).snapshot
        return parser.parse(ToolCall("1", name, Json.parseToJsonElement(input).jsonObject), screen)
    }

    @Test
    fun `reads well-formed calls`() =
        runTest {
            assertTrue(parse("tap_node", """{"node":0}""") is Step.Act)
            assertEquals(
                Step.Act(PhoneAction.Scroll(ScrollDirection.DOWN)),
                parse("scroll", """{"direction":"down"}"""),
            )
            assertEquals(Step.Act(PhoneAction.OpenApp("com.example.maps")), parse("open_app", """{"name":"Maps"}"""))
        }

    @Test
    fun `shortcuts keep the words inside the address`() =
        runTest {
            fun link(step: Step) = (step as Step.Act).action as PhoneAction.OpenLink
            val search = link(parse("search_in", """{"place":"youtube","query":"rock & roll #1"}"""))
            assertEquals("https://www.youtube.com/results?search_query=rock%20%26%20roll%20%231", search.uri)
            assertEquals("com.google.android.youtube", search.app)
            val way = link(parse("show_directions", """{"destination":"the airport"}"""))
            assertEquals("https://www.google.com/maps/dir/?api=1&destination=the%20airport", way.uri)
            assertEquals(
                Step.Act(PhoneAction.SetAlarm(7, 30)),
                parse("set_alarm", """{"hour":7,"minute":30}"""),
            )
        }

    @Test
    fun `rejects anything else`() =
        runTest {
            val calls =
                listOf(
                    "tap_node" to "{}",
                    "tap_node" to """{"node":99}""",
                    "tap_node" to """{"node":-1}""",
                    "tap_node" to """{"node":"0"}""",
                    "type_text" to """{"node":0}""",
                    "scroll" to """{"direction":"sideways"}""",
                    "open_app" to """{"name":"Nothing"}""",
                    "search_in" to """{"place":"bank","query":"x"}""",
                    "search_in" to """{"place":"maps","query":" "}""",
                    "open_settings" to """{"page":"accessibility"}""",
                    "set_timer" to """{"minutes":99999999,"seconds":0}""",
                    "run_shell" to "{}",
                )
            for ((name, input) in calls) assertTrue("$name $input", parse(name, input) is Step.Invalid)
        }

    @Test
    fun `every listed tool is understood`() =
        runTest {
            for (tool in Tools.all) {
                val reason = (parse(tool.name, "{}") as? Step.Invalid)?.reason.orEmpty()
                assertTrue(tool.name, "There is no tool" !in reason)
            }
        }
}
