package app.skydive.core.commands

import app.skydive.core.model.PhoneAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockRequestTest {
    @Test
    fun `reads plain timers`() {
        val timers =
            mapOf(
                "Set a timer for 12 minutes" to 720,
                "set a 5-minute timer." to 300,
                "Start a twenty five minute timer please" to 1500,
                "Set a timer for 1 hour and 5 minutes" to 3900,
                "timer 90 seconds" to 90,
                "set a timer for an hour" to 3600,
                "set a timer for half an hour" to 1800,
                "set a timer for an hour and a half" to 5400,
                "set a timer for two and a half hours" to 9000,
                "Can you set me a timer for one minute" to 60,
            )
        for ((words, seconds) in timers) {
            assertEquals(words, PhoneAction.SetTimer(seconds), ClockRequest.parse(words))
        }
    }

    @Test
    fun `asks which half of the day, and takes only a clear answer`() {
        val seven = ClockRequest.halfless("Set an alarm for 7:30")!!
        assertEquals("7:30, AM or PM?", seven.question)
        for (words in listOf("AM", "a.m.", "A M", "in the morning")) {
            assertEquals(words, PhoneAction.SetAlarm(7, 30), seven.answered(words))
        }
        for (words in listOf("PM", "p.m.", "in the evening")) {
            assertEquals(words, PhoneAction.SetAlarm(19, 30), seven.answered(words))
        }
        for (words in listOf("", "yes", "at night", "am or pm", "(no answer) I didn't hear anything")) {
            assertNull(words, seven.answered(words))
        }
        val twelve = ClockRequest.halfless("set an alarm for 12")!!
        assertEquals(PhoneAction.SetAlarm(0, 0), twelve.answered("am"))
        assertEquals(PhoneAction.SetAlarm(12, 0), twelve.answered("pm"))
        assertNull(twelve.answered("in the evening"))
        for (clear in listOf("set an alarm for 7 am", "set an alarm for 19:00", "set an alarm for 7:75")) {
            assertNull(clear, ClockRequest.halfless(clear))
        }
    }

    @Test
    fun `reads alarms only when the time is clear`() {
        assertEquals(PhoneAction.SetAlarm(7, 30), ClockRequest.parse("Set an alarm for 7:30 a.m."))
        assertEquals(PhoneAction.SetAlarm(19, 0), ClockRequest.parse("set an alarm at 7 PM"))
        assertEquals(PhoneAction.SetAlarm(0, 15), ClockRequest.parse("set an alarm for 12:15 am"))
        assertEquals(PhoneAction.SetAlarm(18, 45), ClockRequest.parse("set an alarm for 18:45"))
        for (unclear in listOf("set an alarm for 7", "set an alarm for 7:75 am", "set an alarm for 7 am tomorrow")) {
            assertNull(unclear, ClockRequest.parse(unclear))
        }
    }

    @Test
    fun `leaves everything unclear to the model`() {
        val unclear =
            listOf(
                "set a timer",
                "set a timer for 12",
                "set a timer for minutes",
                "set a timer for 1.5 hours",
                "set a timer for 5 minutes and 10 minutes",
                "set a timer for 0 minutes",
                "set a timer for 30 hours",
                "set a timer for 99999999999 minutes",
                "set a 10 minute timer and open YouTube",
                "cancel the 5 minute timer",
                "wait 5 minutes",
            )
        for (words in unclear) assertNull(words, ClockRequest.parse(words))
    }

    @Test
    fun `knows a new timer from an old one`() {
        assertTrue(ClockRequest.startsTimer("Set a timer for one and a quarter hours"))
        for (other in listOf("Delete the timer", "Set an alarm", "Stop my timer for eggs")) {
            assertFalse(other, ClockRequest.startsTimer(other))
        }
    }
}
