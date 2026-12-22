package app.skydive.core.safety

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GatedPhoneTest {
    private class FakeDriver(
        var current: ScreenSnapshot,
        private val onPerform: (PhoneAction) -> ScreenSnapshot? = { null },
        private val failure: String? = null,
    ) : PhoneDriver {
        val performed = mutableListOf<PhoneAction>()

        override suspend fun read(): Reading = Reading.Screen(current)

        override suspend fun perform(approval: Approval): String? {
            check(approval.consume())
            performed += approval.action
            onPerform(approval.action)?.let { current = it }
            return failure
        }

        override suspend fun settle() = Unit
    }

    private val calculator =
        screen(1) {
            button("7")
            button("plus")
        }

    @Test
    fun `runs a batch while the screen stays the same`() =
        runTest {
            val driver = FakeDriver(calculator)
            val result =
                GatedPhone(
                    driver,
                    gate(),
                ).perform(listOf(calculator.tap("7"), calculator.tap("plus")), calculator)
            assertEquals(listOf(StepResult.Done, StepResult.Done), result.steps)
            assertEquals(2, driver.performed.size)
        }

    @Test
    fun `gap 3 - drops the rest of a batch once an action changes the screen`() =
        runTest {
            val next =
                screen(2) {
                    button("7")
                    button("Delete")
                }
            val driver = FakeDriver(calculator, onPerform = { next })
            val batch = listOf(calculator.tap("7"), calculator.tap("plus"), calculator.tap("7"))
            val result = GatedPhone(driver, gate()).perform(batch, calculator)
            assertEquals(listOf(StepResult.Done, StepResult.Dropped, StepResult.Dropped), result.steps)
            assertEquals(1, driver.performed.size)
            assertEquals(Reading.Screen(next), result.reading)
        }

    @Test
    fun `a question or a failure stops the batch and nothing is performed`() =
        runTest {
            val chat =
                screen(1) {
                    button("Send")
                    button("Attach")
                }
            val asking = FakeDriver(chat)
            val asked = GatedPhone(asking, gate()).perform(listOf(chat.tap("Send"), chat.tap("Attach")), chat)
            assertTrue(asked.steps[0] is StepResult.NeedsConfirmation)
            assertEquals(StepResult.Dropped, asked.steps[1])
            assertTrue(asking.performed.isEmpty())

            val failing = FakeDriver(chat, failure = "No response")
            val failed = GatedPhone(failing, gate()).perform(listOf(chat.tap("Attach"), chat.tap("Attach")), chat)
            assertEquals(listOf(StepResult.Failed("No response"), StepResult.Dropped), failed.steps)
        }

    @Test
    fun `gap 2 - the first look at a protected app shows only its name`() =
        runTest {
            val bank = screen(packageName = "com.chase.sig.android") { text("Balance 1,234.56") }
            val phone = GatedPhone(FakeDriver(bank), gate(names = mapOf("com.chase.sig.android" to "Chase")))
            assertEquals(Reading.Blocked("com.chase.sig.android", "Chase"), phone.look())
        }

    @Test
    fun `gap 2 - an action that opens a protected app doesn't reveal it`() =
        runTest {
            val bank = screen(2, "com.chase.sig.android") { text("Balance 1,234.56") }
            val driver = FakeDriver(calculator, onPerform = { bank })
            val result = GatedPhone(driver, gate()).perform(calculator.tap("7"), calculator)
            assertTrue(result.reading is Reading.Blocked)
        }

    @Test
    fun `an answer performs the action once`() =
        runTest {
            val clock = TestClock()
            val chat = screen(1) { button("Send") }
            val driver = FakeDriver(chat)
            val phone = GatedPhone(driver, gate(clock))
            val request = (phone.perform(chat.tap("Send"), chat).steps[0] as StepResult.NeedsConfirmation).request
            clock.now += 1_000
            assertEquals(listOf(StepResult.Done), phone.answer(request, true).steps)
            assertTrue(phone.answer(request, true).steps[0] is StepResult.Refused)
            assertEquals(1, driver.performed.size)
        }
}
