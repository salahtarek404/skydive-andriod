package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.StepResult
import kotlinx.coroutines.delay

/**
 * Replays a saved routine without a model. Each step waits for its element, goes through the safety gate like any
 * other action, and the run stops at the first step that doesn't fit what is on the screen.
 */
class RoutineTask(
    private val phone: GatedPhone,
    private val user: User,
) {
    suspend fun run(routine: Routine): Outcome {
        routine.steps.forEachIndexed { index, step ->
            user.working("${routine.name}: step ${index + 1} of ${routine.steps.size}")
            val problem = perform(step)
            if (problem != null) {
                return Outcome(false, "I stopped ${routine.name} at step ${index + 1}. $problem")
            }
        }
        return Outcome(true, "I ran ${routine.name}.")
    }

    /** Returns null when the step was done, or why it wasn't. */
    private suspend fun perform(step: RoutineStep): String? {
        val (action, screen) = ready(step) ?: return "The screen doesn't look as it did when you saved it."
        val (problem, after) = act(action, screen)
        if (problem != null || !step.enter) return problem
        val field = after?.let { step.target?.find(it, step.app) } ?: return "I typed, but couldn't press Enter."
        return act(PhoneAction.Submit(field.id), after).first
    }

    /** Waits for the step's screen, and aims the action at the element on it. */
    private suspend fun ready(step: RoutineStep): Pair<PhoneAction, ScreenSnapshot>? {
        repeat(LOOKS) {
            when (val reading = phone.look()) {
                is Reading.Screen -> aim(step, reading.snapshot)?.let { return it to reading.snapshot }
                is Reading.Blocked -> return null
                is Reading.Unavailable -> Unit
            }
            delay(LOOK_MS)
        }
        return null
    }

    private fun aim(
        step: RoutineStep,
        screen: ScreenSnapshot,
    ): PhoneAction? {
        val action = step.action
        val target = step.target
        if (target == null) {
            // Scrolling only makes sense in the app it was done in. Opening things works from anywhere.
            return action.takeUnless { it is PhoneAction.Scroll && screen.packageName != step.app }
        }
        val id = target.find(screen, step.app)?.id ?: return null
        return when (action) {
            is PhoneAction.Tap -> action.copy(target = id)
            is PhoneAction.LongPress -> action.copy(target = id)
            is PhoneAction.TypeText -> action.copy(target = id)
            is PhoneAction.Submit -> action.copy(target = id)
            is PhoneAction.Scroll -> action.copy(target = id)
            else -> null
        }
    }

    /** A risky step is asked about every time, however often the routine has run. */
    private suspend fun act(
        action: PhoneAction,
        screen: ScreenSnapshot,
    ): Pair<String?, ScreenSnapshot?> {
        var batch = phone.perform(action, screen)
        var result = batch.steps.single()
        if (result is StepResult.NeedsConfirmation) {
            val yes = user.confirm(result.request).yes
            batch = phone.answer(result.request, yes)
            result = batch.steps.single()
            if (!yes) return "You didn't say yes." to null
        }
        val problem =
            when (result) {
                StepResult.Done -> null
                is StepResult.Failed -> result.reason
                is StepResult.Refused -> result.reason
                StepResult.Dropped, is StepResult.NeedsConfirmation -> "Something came in between."
            }
        return problem to (batch.reading as? Reading.Screen)?.snapshot
    }

    private companion object {
        const val LOOKS = 20
        const val LOOK_MS = 300L
    }
}
