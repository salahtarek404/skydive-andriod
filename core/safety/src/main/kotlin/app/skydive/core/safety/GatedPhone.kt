package app.skydive.core.safety

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The hands and eyes. An implementation can act only on an [Approval]. */
interface PhoneDriver {
    suspend fun read(): Reading

    /** Returns null on success, [STALE] if the approved element is no longer there, or what went wrong. */
    suspend fun perform(approval: Approval): String?

    /** Waits until the screen stops changing after an action. */
    suspend fun settle()

    companion object {
        const val STALE = "The element changed just now."
    }
}

sealed interface StepResult {
    data object Done : StepResult

    data class Refused(
        val rule: Rule,
        val reason: String,
    ) : StepResult

    data class NeedsConfirmation(
        val request: ConfirmationRequest,
    ) : StepResult

    data class Failed(
        val reason: String,
    ) : StepResult

    /** Not tried, because an earlier step changed the screen or didn't finish. */
    data object Dropped : StepResult
}

/** The results of a batch, and the screen to choose the next actions from. */
data class BatchResult(
    val steps: List<StepResult>,
    val reading: Reading,
)

/** The only way to use the phone: look, propose actions, and get back a new screen. */
class GatedPhone(
    private val driver: PhoneDriver,
    private val gate: SafetyGate,
) {
    private val turn = Mutex()

    suspend fun look(): Reading = turn.withLock { read() }

    /** Runs actions chosen from [seen] until one of them changes the screen or can't finish. */
    suspend fun perform(
        actions: List<PhoneAction>,
        seen: ScreenSnapshot,
    ): BatchResult =
        turn.withLock {
            var reading = read()
            val results = mutableListOf<StepResult>()
            for (action in actions) {
                val before = reading
                val result = finish(gate.review(action, seen, reading))
                results += result
                if (result != StepResult.Done) break
                driver.settle()
                reading = read()
                if (changed(before, reading)) break
            }
            repeat(actions.size - results.size) { results += StepResult.Dropped }
            BatchResult(results, reading)
        }

    suspend fun perform(
        action: PhoneAction,
        seen: ScreenSnapshot,
    ): BatchResult = perform(listOf(action), seen)

    /** Continues a risky action after the user's answer, checking the target again first. */
    suspend fun answer(
        request: ConfirmationRequest,
        yes: Boolean,
    ): BatchResult =
        turn.withLock {
            val result = finish(gate.answer(request, yes, read()))
            if (result == StepResult.Done) driver.settle()
            BatchResult(listOf(result), read())
        }

    /** Every screen leaves through here, so a protected app's contents never do. */
    private suspend fun read(): Reading = gate.screen(driver.read())

    private suspend fun finish(verdict: Verdict): StepResult =
        when (verdict) {
            is Verdict.Refused -> StepResult.Refused(verdict.rule, verdict.reason)
            is Verdict.NeedsConfirmation -> StepResult.NeedsConfirmation(verdict.request)
            is Verdict.Allowed ->
                when (val problem = driver.perform(verdict.approval)) {
                    null -> StepResult.Done
                    PhoneDriver.STALE -> StepResult.Refused(Rule.STALE_SCREEN, problem)
                    else -> StepResult.Failed(problem)
                }
        }

    private fun changed(
        before: Reading,
        after: Reading,
    ): Boolean =
        before !is Reading.Screen || after !is Reading.Screen || before.snapshot.layout != after.snapshot.layout
}
