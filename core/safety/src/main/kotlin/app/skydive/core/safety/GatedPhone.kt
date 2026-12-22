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

    /** A picture of the whole screen, or null when Android gives none. Only [GatedPhone] may ask for it. */
    suspend fun capture(): Picture? = null

    /** Waits until the screen stops changing after an action. */
    suspend fun settle()

    companion object {
        const val STALE = "The element changed just now."
    }
}

/** A JPEG of the screen. [width] and [height] are the screen's own size, whatever size the JPEG is. */
class Picture(
    val jpeg: ByteArray,
    val width: Int,
    val height: Int,
)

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

    /**
     * A picture of the screen last [seen], for apps that give no words to read. None is taken of a protected app,
     * of a screen with a private field, or of the system's own pages such as notifications and the lock screen,
     * and one is thrown away if the screen changed to any of those while it was taken.
     */
    suspend fun picture(seen: ScreenSnapshot): Picture? =
        turn.withLock {
            if (!mayShow(read(), seen)) return@withLock null
            driver.capture()?.takeIf { mayShow(read(), seen) }
        }

    private fun mayShow(
        reading: Reading,
        seen: ScreenSnapshot,
    ): Boolean {
        val now = (reading as? Reading.Screen)?.snapshot ?: return false
        return now.packageName == seen.packageName &&
            now.packageName != SYSTEM_UI &&
            now.nodes.none { it.secret }
    }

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

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
    }

    private fun changed(
        before: Reading,
        after: Reading,
    ): Boolean =
        before !is Reading.Screen || after !is Reading.Screen || before.snapshot.layout != after.snapshot.layout
}
