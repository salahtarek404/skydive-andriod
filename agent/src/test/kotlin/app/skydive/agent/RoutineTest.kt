package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.safety.ConfirmationRequest
import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.button
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoutineTest {
    private class Owner(
        private val yes: Boolean,
    ) : User {
        var asked = 0

        override suspend fun say(text: String) = Unit

        override suspend fun ask(question: String) = ""

        override suspend fun confirm(request: ConfirmationRequest) = Consent(yes).also { asked++ }
    }

    private suspend fun tapOf(
        phone: FakePhone,
        index: Int,
    ): RoutineStep? {
        val screen = (phone.gated.look() as Reading.Screen).snapshot
        return RoutineStep.of(PhoneAction.Tap(screen.nodes[index].id), screen)
    }

    @Test
    fun `finds the button by its name, wherever it moved, and survives saving`() =
        runTest {
            val step = tapOf(FakePhone(APP, listOf(button("Lights"))), 0)!!
            val phone = FakePhone(APP, listOf(button("New"), button("Lights")))
            val routine = Routine.decode(Routine.encode(listOf(Routine("Evening", listOf(step))))).single()
            assertEquals(Outcome(true, "I ran Evening."), RoutineTask(phone.gated, Owner(false)).run(routine))
            assertEquals(1, (phone.done.single() as PhoneAction.Tap).target.index)
        }

    @Test
    fun `asks again before sending, and does nothing without a yes`() =
        runTest {
            val step = tapOf(FakePhone(APP, listOf(button("Send"))), 0)!!
            val phone = FakePhone(APP, listOf(button("Send")))
            val owner = Owner(yes = false)
            val outcome = RoutineTask(phone.gated, owner).run(Routine("Report", listOf(step)))
            assertEquals(false, outcome.finished)
            assertEquals(1, owner.asked)
            assertEquals(emptyList<PhoneAction>(), phone.done)
        }

    @Test
    fun `stops when the screen differs, and won't save what it couldn't find again`() =
        runTest {
            val step = tapOf(FakePhone(APP, listOf(button("Lights"))), 0)!!
            val phone = FakePhone(APP, listOf(button("Heating")))
            assertEquals(false, RoutineTask(phone.gated, Owner(true)).run(Routine("Evening", listOf(step))).finished)
            assertEquals(emptyList<PhoneAction>(), phone.done)
            assertNull(tapOf(FakePhone(APP, listOf(button("Add"), button("Add"))), 0))
        }
}
