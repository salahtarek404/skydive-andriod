package app.skydive.agent

import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.safety.ConfirmationRequest
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.StepResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withContext

/** The person using the phone. */
interface User {
    suspend fun say(text: String)

    suspend fun ask(question: String): String

    /** True only for a clear yes. */
    suspend fun confirm(request: ConfirmationRequest): Boolean
}

data class Outcome(
    val finished: Boolean,
    val message: String,
)

/**
 * Looks at the screen, lets the model choose, acts through the safety gate, and looks again.
 * The model never gets a protected app's screen, and never acts without the gate.
 */
class AgentLoop(
    private val backend: AgentBackend,
    private val phone: GatedPhone,
    private val user: User,
    private val tools: ToolParser,
    private val maxSteps: Int = 40,
) {
    private class Stop(
        val outcome: Outcome,
    ) : Exception()

    suspend fun run(task: String): Outcome {
        var session: AgentSession? = null
        return try {
            // Checked before anything reaches the provider, the task included.
            val first = readable()
            session = backend.startSession(task)
            steps(session, first)
        } catch (stop: Stop) {
            stop.outcome
        } catch (failure: BackendException) {
            Outcome(false, failure.message)
        } finally {
            withContext(NonCancellable) { session?.endSession() }
        }
    }

    private suspend fun steps(
        session: AgentSession,
        first: ScreenSnapshot,
    ): Outcome {
        var screen = first
        var results = emptyList<ToolResult>()
        var idle = 0
        repeat(maxSteps) {
            val calls = session.step(Observation(results, ScreenPrompt.of(screen))).toList()
            if (calls.isEmpty()) return Outcome(true, "Done.")
            results = runCalls(calls, screen)
            val next = readable()
            idle = if (next.layout == screen.layout) idle + 1 else 0
            if (idle >= MAX_IDLE) return Outcome(false, "I'm stuck: nothing on the screen is changing.")
            screen = next
        }
        return Outcome(false, "I stopped after $maxSteps steps without finishing.")
    }

    /** Runs calls in order. Once one changes the screen or fails, the rest are dropped. */
    private suspend fun runCalls(
        calls: List<ToolCall>,
        screen: ScreenSnapshot,
    ): List<ToolResult> {
        var dropping = false
        return calls.map { call ->
            if (dropping) {
                ToolResult(call.id, "Not done, because an earlier step came first. Look at the new screen.", true)
            } else {
                val done = runCall(call, screen)
                dropping = done.stopsBatch
                ToolResult(call.id, done.text, done.isError)
            }
        }
    }

    private class Done(
        val text: String,
        val isError: Boolean = false,
        val stopsBatch: Boolean = isError,
    )

    private suspend fun runCall(
        call: ToolCall,
        screen: ScreenSnapshot,
    ): Done =
        when (val step = tools.parse(call, screen)) {
            is Step.Invalid -> Done(step.reason, isError = true)
            is Step.Finish -> throw Stop(Outcome(true, step.summary))
            is Step.Say -> Done("Said.").also { user.say(step.text) }
            is Step.Ask -> Done("The user answered: ${user.ask(step.question)}", stopsBatch = true)
            is Step.Wait -> Done("Waited.", stopsBatch = true).also { delay(WAIT_MS) }
            is Step.Act -> act(step, screen)
        }

    private suspend fun act(
        step: Step.Act,
        screen: ScreenSnapshot,
    ): Done {
        var batch = phone.perform(step.action, screen)
        var result = batch.steps.single()
        if (result is StepResult.NeedsConfirmation) {
            val yes = user.confirm(result.request)
            batch = phone.answer(result.request, yes)
            result = batch.steps.single()
            if (!yes) return Done("The user said no. Don't try this again unless they ask.", isError = true)
        }
        val now = (batch.reading as? Reading.Screen)?.snapshot
        return when (result) {
            StepResult.Done -> Done("Done.", stopsBatch = now?.layout != screen.layout)
            StepResult.Dropped -> Done("Not done.", isError = true)
            is StepResult.Failed -> Done(result.reason, isError = true)
            is StepResult.Refused -> Done("Not allowed: ${result.reason}", isError = true)
            is StepResult.NeedsConfirmation -> Done("This needs the user's yes.", isError = true)
        }
    }

    private suspend fun readable(): ScreenSnapshot {
        repeat(LOOKS) {
            when (val reading = phone.look()) {
                is Reading.Screen -> return reading.snapshot
                is Reading.Blocked ->
                    throw Stop(Outcome(false, "I stopped because ${reading.appName} is a protected app."))
                is Reading.Unavailable -> delay(LOOK_EVERY_MS)
            }
        }
        throw Stop(Outcome(false, "I can't read this screen."))
    }

    private companion object {
        const val WAIT_MS = 2_000L
        const val LOOKS = 20
        const val LOOK_EVERY_MS = 300L

        /** Enough waits for a long ad, few enough to notice a dead end. */
        const val MAX_IDLE = 8
    }
}
