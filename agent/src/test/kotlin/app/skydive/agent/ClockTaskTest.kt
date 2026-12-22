package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.safety.ConfirmationRequest
import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.button
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class ClockTaskTest {
    private val user =
        object : User {
            override suspend fun say(text: String) = Unit

            override suspend fun ask(question: String) = ""

            override suspend fun confirm(request: ConfirmationRequest) = Consent(false)
        }

    private suspend fun run(
        action: PhoneAction,
        vararg shown: String,
    ): Pair<Outcome, List<PhoneAction>> {
        val phone = FakePhone { _, _ -> show(APP, *shown.map(::button).toTypedArray()) }
        return ClockTask(phone.gated, user).run(action) to phone.done
    }

    @Test
    fun `sets a timer once and says so only when it is running`() =
        runTest {
            val timer = PhoneAction.SetTimer(720)
            val (running, done) = run(timer, "00:11:58", "Pause")
            assertEquals(Outcome(true, "Your 12 minute timer is set."), running)
            assertEquals(listOf<PhoneAction>(timer), done)
            for (other in listOf("00:12:00", "03:11:58", "Start")) {
                val (unseen, tries) = run(timer, other)
                assertFalse(other, unseen.finished)
                assertEquals(1, tries.size)
            }
        }

    @Test
    fun `still finds a timer that a slow phone showed late`() =
        runTest {
            val time = TestTimeSource()
            val phone =
                FakePhone { _, _ ->
                    time += 20.seconds
                    show(APP, button("00:02:32"))
                }
            assertTrue(ClockTask(phone.gated, user, time).run(PhoneAction.SetTimer(180)).finished)
        }

    @Test
    fun `finds an alarm on either clock face`() =
        runTest {
            for (face in listOf("7:30 PM", "19:30")) assertTrue(run(PhoneAction.SetAlarm(19, 30), face).first.finished)
        }

    @Test
    fun `reports a clock that says no`() =
        runTest {
            val phone = FakePhone().apply { problems += "No app can open that." }
            val outcome = ClockTask(phone.gated, user).run(PhoneAction.SetTimer(60))
            assertEquals(Outcome(false, "I couldn't set it. No app can open that."), outcome)
        }
}
