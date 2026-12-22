package app.skydive.agent

import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.button
import app.skydive.core.safety.testing.field
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScriptTest {
    @Test
    fun `finds only an element that is the one`() =
        runTest {
            val phone = FakePhone()
            phone.show(APP, button("Send"), button("Send later"), button("Delete"), button("Delete"), field("Search"))
            val screen = (phone.gated.look() as app.skydive.core.model.Reading.Screen).snapshot
            val tap = { words: String -> ScriptStep(ScriptStep.Does.TAP, words).find(screen)?.id?.index }
            assertEquals(0, tap("send"))
            assertEquals(1, tap("later"))
            assertNull(tap("Delete"))
            assertNull(tap("Pay"))
            assertNull(tap(""))
            assertEquals(4, ScriptStep(ScriptStep.Does.TYPE).find(screen)?.id?.index)
        }

    @Test
    fun `the step log names the button and never copies what was typed`() =
        runTest {
            val phone = FakePhone()
            phone.show(APP, button("Stop"), field("Search"))
            val screen = (phone.gated.look() as app.skydive.core.model.Reading.Screen).snapshot
            val input = JsonObject(mapOf("node" to JsonPrimitive(0), "text" to JsonPrimitive("private words")))
            val line = StepLog.asked(ToolCall("1", "type_text", input), screen)
            assertEquals("type_text node=0 BUTTON “Stop” text=(13 characters)", line)
        }
}
