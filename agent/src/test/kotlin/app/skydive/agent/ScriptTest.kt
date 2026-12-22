package app.skydive.agent

import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.button
import app.skydive.core.safety.testing.field
import kotlinx.coroutines.test.runTest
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
}
