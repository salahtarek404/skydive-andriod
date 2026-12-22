package app.skydive.android

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.safety.PhoneDriver
import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.HOME
import app.skydive.core.safety.testing.button
import app.skydive.core.safety.testing.field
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
    fun `says which step was slow`() =
        runTest {
            val phone = searchable()
            phone.problems += listOf(null, PhoneDriver.STALE)
            var time = 0L
            val result = SelfTest(phone.gated) { time.also { time += 5_000 } }.check(notes)
            assertTrue(result.passed)
            assertTrue(result.detail, "Slow: waited 5 s after “${PhoneDriver.STALE}”." in result.detail)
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
            assertTrue(
                result.detail,
                result.detail.startsWith("The typed text didn't appear. (1 elements, 1 text fields"),
            )
        }

    @Test
    fun `fails when the app doesn't open and names what is in front`() =
        runTest {
            val result = SelfTest(FakePhone().gated).check(notes)
            assertFalse(result.passed)
            assertEquals("The app didn't open. ($HOME is in front.)", result.detail)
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

    @Test
    fun `taps the search box, not a chip that only has search in its id`() =
        runTest {
            val chip = button("Gas").copy(resourceName = "search_omnibox_chip")
            val phone =
                FakePhone { action, target ->
                    when (action) {
                        is PhoneAction.OpenApp -> show(APP, chip, button("Search here"))
                        is PhoneAction.Tap ->
                            if (target?.text ==
                                "Search here"
                            ) {
                                show(APP, field("Search", focused = true))
                            }
                        is PhoneAction.TypeText -> show(APP, field("Search", action.text, focused = true))
                        else -> Unit
                    }
                }
            val result = SelfTest(phone.gated).check(notes)
            assertTrue(result.detail, result.passed)
            assertTrue(result.detail, "Search here" in result.detail)
        }

    @Test
    fun `looks again when the screen moves before the tap`() =
        runTest {
            val phone = searchable()
            // The gate reads the screen again before acting. The search button has moved by then.
            phone.beforeRead = { read ->
                if (phone.front == APP && read == 5L) phone.show(APP, *Array(9) { button("Row $it") }, button("Search"))
            }
            val result = SelfTest(phone.gated).check(notes)
            assertTrue(result.detail, result.passed)
        }

    @Test
    fun `failure details never repeat words from the screen`() =
        runTest {
            val phone =
                FakePhone { action, _ ->
                    if (action is PhoneAction.OpenApp) show(APP, button("Dinner with Sam"), button("Inbox"))
                }
            val detail = SelfTest(phone.gated).check(notes).detail
            assertTrue(detail, detail.startsWith("No search box found. (2 elements"))
            assertFalse(detail, "Sam" in detail || "Inbox" in detail)
        }

    @Test
    fun `goes back from a deeper page and closes a pop-up to reach the search box`() =
        runTest {
            val phone =
                FakePhone { action, target ->
                    when {
                        action is PhoneAction.OpenApp -> show(APP, button("Storage"), button("Account"))
                        action == PhoneAction.Global(GlobalKey.BACK) -> show(APP, button("Continue"), button("Not now"))
                        target?.text == "Not now" -> show(APP, button("Search"))
                        target?.text == "Search" -> show(APP, field("Search", focused = true))
                        action is PhoneAction.TypeText -> show(APP, field("Search", action.text, focused = true))
                    }
                }
            val result = SelfTest(phone.gated).check(notes)
            assertTrue(result.detail, result.passed)
        }

    @Test
    fun `never presses Continue or Agree for the user`() =
        runTest {
            val phone =
                FakePhone { action, _ ->
                    if (action is PhoneAction.OpenApp) show(APP, button("Continue"), button("Agree"))
                }
            assertFalse(SelfTest(phone.gated).check(notes).passed)
            assertFalse(phone.done.any { it is PhoneAction.Tap })
        }

    @Test
    fun `skips voice search and accepts a search page in a helper app`() =
        runTest {
            val phone =
                FakePhone { action, target ->
                    when (action) {
                        is PhoneAction.OpenApp -> show(APP, button("Voice search"), button("Search this whole app"))
                        is PhoneAction.Tap ->
                            if (target?.text ==
                                "Search this whole app"
                            ) {
                                show("$APP.search", field("Search", focused = true))
                            }
                        is PhoneAction.TypeText -> show("$APP.search", field("Search", action.text, focused = true))
                        else -> Unit
                    }
                }
            val result = SelfTest(phone.gated).check(notes)
            assertTrue(result.detail, result.passed)
        }

    @Test
    fun `looks again when the element changes under the finger`() =
        runTest {
            val phone = searchable()
            phone.problems += listOf(null, PhoneDriver.STALE)
            val result = SelfTest(phone.gated).check(notes)
            assertTrue(result.detail, result.passed)
        }
}
