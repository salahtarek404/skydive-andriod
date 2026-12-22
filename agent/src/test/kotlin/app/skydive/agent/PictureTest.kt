package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Point
import app.skydive.core.model.Reading
import app.skydive.core.safety.Picture
import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.button
import app.skydive.core.safety.testing.field
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureTest {
    private val tools = ToolParser { APP }
    private val tap =
        ToolCall("1", "tap_point", JsonObject(mapOf("x" to JsonPrimitive(500), "y" to JsonPrimitive(250))))

    private suspend fun picture(phone: FakePhone): Picture? {
        val screen = (phone.read() as Reading.Screen).snapshot
        return phone.gated.picture(screen)
    }

    @Test
    fun `takes no picture of a private field, a protected app or the system's pages`() =
        runTest {
            assertNotNull(picture(FakePhone(APP, listOf(button("Play")))))
            assertNull(picture(FakePhone(APP, listOf(field("Password", secret = true)))))
            assertNull(picture(FakePhone("com.chase.sig.android", listOf(button("Play")))))
            assertNull(picture(FakePhone("com.android.systemui", listOf(button("Play")))))
        }

    @Test
    fun `a spot can only be tapped on a screen that was pictured`() =
        runTest {
            val screen = (FakePhone().gated.look() as Reading.Screen).snapshot
            val step = tools.parse(tap, screen, Picture(ByteArray(0), 1000, 2000))
            assertEquals(PhoneAction.TapPoint(Point(500, 500)), (step as Step.Act).action)
            assertTrue(tools.parse(tap, screen) is Step.Invalid)
        }
}
