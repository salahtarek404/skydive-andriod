package app.skydive.android

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfTestTest {
    private val notes = InstalledApp("Notes", APP)

    /** An app whose search button opens a search box that keeps what is typed. */
    private fun searchable() =
        FakePhone { action, target ->
            when (action) {
                is PhoneAction.OpenApp -> show(APP, button("New note"), button("Search"))
                is PhoneAction.Tap -> if (target?.text == "Search") show(APP, field("Search notes", focused = true))
                is PhoneAction.TypeText -> show(APP, field("Search notes", action.text, focused = true))
                else -> Unit
            }
        }

    @Test
    fun `passes after a tap, typing and clearing, then leaves`() =
        runTest {
            val phone = searchable()
            val result = SelfTest(phone.gated).check(notes)
            assertTrue(result.detail, result.passed)
            val typed = phone.done.filterIsInstance<PhoneAction.TypeText>()
            assertEquals(listOf(SelfTest.SAMPLE, ""), typed.map { it.text })
            assertEquals(1, phone.done.count { it is PhoneAction.Tap })
            assertFalse(phone.done.any { it is PhoneAction.Submit })
            assertEquals(PhoneAction.Global(GlobalKey.HOME), phone.done.last())
        }

    @Test
    fun `fails when the typed text never shows up`() =
        runTest {
            val phone =
                FakePhone { action, _ ->
                    if (action is PhoneAction.OpenApp) show(APP, field("Search", focused = true))
                }
            val result = SelfTest(phone.gated).check(notes)
            assertFalse(result.passed)
            assertEquals("The typed text didn't appear.", result.detail)
        }

    @Test
    fun `fails when the app doesn't open and names what is in front`() =
        runTest {
            val result = SelfTest(FakePhone().gated).check(notes)
            assertFalse(result.passed)
            assertEquals("The app didn't open. $HOME is in front.", result.detail)
        }

    @Test
    fun `never types in a password field`() =
        runTest {
            val phone =
                FakePhone { action, _ ->
                    if (action is PhoneAction.OpenApp) show(APP, field("Search", focused = true, secret = true))
                }
            assertFalse(SelfTest(phone.gated).check(notes).passed)
            assertFalse(phone.done.any { it is PhoneAction.TypeText })
        }

    @Test
    fun `refuses to open a protected app`() =
        runTest {
            val phone = FakePhone()
            assertFalse(SelfTest(phone.gated).check(InstalledApp("Bitwarden", "com.x8bit.bitwarden")).passed)
            assertFalse(phone.done.any { it is PhoneAction.OpenApp })
        }
}
