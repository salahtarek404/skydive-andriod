package app.skydive.android

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.button
import app.skydive.core.safety.testing.field
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRunnerTest {
    private val apps = listOf(InstalledApp("Notes", APP), InstalledApp("Settings", "com.android.settings"))

    private fun runner(phone: FakePhone) = CommandRunner(phone.gated, apps)

    @Test
    fun `runs plain commands`() =
        runTest {
            val phone = FakePhone(APP, listOf(button("Display"), field("Name", focused = true)))
            val lines = listOf("open Settings", "tap display", "type Hello", "back")
            for (line in lines) assertNull(line, runner(phone).run(line))
            assertEquals(PhoneAction.OpenApp("com.android.settings"), phone.done[0])
            assertTrue(phone.done[1] is PhoneAction.Tap)
            assertEquals("Hello", (phone.done[2] as PhoneAction.TypeText).text)
            assertEquals(PhoneAction.Global(GlobalKey.BACK), phone.done[3])
        }

    @Test
    fun `stops at risky buttons without pressing them`() =
        runTest {
            for (name in listOf("Send", "Pay now", "Delete")) {
                val phone = FakePhone(APP, listOf(button(name)))
                val problem = runner(phone).run("tap $name")
                assertTrue("$problem", problem.orEmpty().startsWith("This needs your yes first"))
                assertTrue(phone.done.isEmpty())
            }
        }

    @Test
    fun `says why a command can't run`() =
        runTest {
            val phone = FakePhone(APP, listOf(button("Edit"), button("Edit")))
            assertEquals("I don't know that command.", runner(phone).run("dance"))
            assertEquals("I can't find one app called “Maps”.", runner(phone).run("open Maps"))
            assertEquals("There are 2 matches for “Edit”.", runner(phone).run("tap Edit"))
            assertEquals("There is no text field on this screen.", runner(phone).run("type hi"))
            assertTrue(phone.done.isEmpty())
        }
}
