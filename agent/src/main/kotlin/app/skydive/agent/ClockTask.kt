package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.UiNode
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.StepResult
import kotlinx.coroutines.delay
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Sets a timer or an alarm through the clock app's own request, once, without a model or its dials. */
class ClockTask(
    private val phone: GatedPhone,
    private val user: User,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    suspend fun run(action: PhoneAction): Outcome {
        user.working(if (action is PhoneAction.SetAlarm) "Setting an alarm" else "Setting a timer")
        val screen =
            when (val reading = readable()) {
                is Reading.Screen -> reading.snapshot
                is Reading.Blocked -> return Outcome(false, "I stopped because ${reading.appName} is a protected app.")
                is Reading.Unavailable -> return Outcome(false, "I can't read this screen.")
            }
        val asked = clock.markNow()
        val problem =
            when (val result = phone.perform(action, screen).steps.single()) {
                StepResult.Done -> null
                is StepResult.Failed -> result.reason
                is StepResult.Refused -> result.reason
                StepResult.Dropped, is StepResult.NeedsConfirmation -> "Something came in between."
            }
        if (problem != null) return Outcome(false, "I couldn't set it. $problem")
        val name = name(action)
        repeat(LOOKS) {
            if (shows(action, asked)) return Outcome(true, "Your $name is set.")
            delay(LOOK_MS)
        }
        return Outcome(false, "The clock accepted your $name, but I can't see it. Please check.")
    }

    private suspend fun readable(): Reading {
        repeat(LOOKS) {
            val reading = phone.look()
            if (reading !is Reading.Unavailable) return reading
            delay(LOOK_MS)
        }
        return phone.look()
    }

    private suspend fun shows(
        action: PhoneAction,
        asked: TimeMark,
    ): Boolean {
        val screen = (phone.look() as? Reading.Screen)?.snapshot ?: return false
        return when (action) {
            // A running timer has already lost a second. The clock's shortcut buttons show the full time.
            is PhoneAction.SetTimer ->
                {
                    // A slow phone takes a while to open the clock, and the timer runs down meanwhile.
                    val gone = asked.elapsedNow().inWholeSeconds.toInt() + LATE
                    Countdown.times(screen.nodes).any { it in action.seconds - gone until action.seconds && it > 0 }
                }
            is PhoneAction.SetAlarm -> screen.nodes.any { shows(it, clockFaces(action)) }
            else -> false
        }
    }

    private fun shows(
        node: UiNode,
        faces: Set<String>,
    ) = time.findAll("${node.text} ${node.description} ${node.childText}").any { it.value in faces }

    private fun clockFaces(alarm: PhoneAction.SetAlarm): Set<String> {
        val minute = two(alarm.minute)
        val short = (alarm.hour + NOON - 1) % NOON + 1
        return listOf(alarm.hour, short).flatMap { listOf("$it:$minute", "${two(it)}:$minute") }.toSet()
    }

    private fun two(number: Int) = number.toString().padStart(2, '0')

    private fun name(action: PhoneAction): String =
        when (action) {
            is PhoneAction.SetTimer -> "${duration(action.seconds)} timer"
            is PhoneAction.SetAlarm -> {
                val half = if (action.hour < NOON) "AM" else "PM"
                "${(action.hour + NOON - 1) % NOON + 1}:${two(action.minute)} $half alarm"
            }
            else -> "request"
        }

    private fun duration(seconds: Int): String {
        val parts =
            listOf(
                seconds / (SIXTY * SIXTY) to "hour",
                seconds / SIXTY % SIXTY to "minute",
                seconds % SIXTY to "second",
            )
        return parts.filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }
    }

    private companion object {
        val time = Regex("\\d{1,2}:\\d{2}")
        const val LOOKS = 8
        const val LOOK_MS = 400L
        const val LATE = 15
        const val SIXTY = 60
        const val NOON = 12
    }
}
