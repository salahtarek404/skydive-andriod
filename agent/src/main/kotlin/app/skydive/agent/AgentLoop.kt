package app.skydive.agent

import app.skydive.core.commands.ClockRequest
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import app.skydive.core.safety.ConfirmationRequest
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.Picture
import app.skydive.core.safety.SearchWords
import app.skydive.core.safety.StepResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

/** The person using the phone. */
interface User {
    /** Shows what is happening now, so a pause never looks like a crash. */
    suspend fun working(status: String) = Unit

    suspend fun say(text: String)

    suspend fun ask(question: String): String

    suspend fun confirm(request: ConfirmationRequest): Consent
}

/** [yes] is true only for a clear yes. [words] is what the user said, which may be a new wish. */
data class Consent(
    val yes: Boolean,
    val words: String = "",
)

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
    private val maxSteps: Int = 60,
    /** Told each thing the model asked for and what came of it, to find out why a task went wrong. */
    private val trace: (String) -> Unit = {},
) {
    /** [app] is where the results opened. It is null until the next screen is read. */
    private data class Search(
        val words: String,
        val app: String?,
    )

    private var lastSearch: Search? = null
    private var loading = false
    private var unproven = 0
    private var newTimer = false
    private var timerSet = false
    private var accepted = ""
    private val refusals = Refusals()
    private val sentOnce = SentOnce()
    private var resends = 0
    private var picture: Picture? = null
    private val done = mutableListOf<RoutineStep>()
    private var unrepeatable = false

    /** What the task did, for saving as a routine. Null when nothing was done or a step can't be found again. */
    fun routine(): List<RoutineStep>? = done.toList().takeUnless { unrepeatable || it.isEmpty() }

    private class Stop(
        val outcome: Outcome,
    ) : Exception()

    suspend fun run(task: String): Outcome {
        var session: AgentSession? = null
        newTimer = ClockRequest.startsTimer(task)
        return try {
            // Checked before anything reaches the provider, the task included.
            val first = readable()
            session = backend.startSession(task)
            steps(session, first)
        } catch (stop: Stop) {
            stop.outcome
        } catch (failure: BackendException) {
            // What the clock already took stays set, so a later failure mustn't read as if it wasn't.
            Outcome(false, accepted + failure.message)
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
        var silent = 0
        repeat(maxSteps) {
            user.working("Thinking")
            picture = if (wordless(screen)) phone.picture(screen) else null
            val jpeg = picture?.let { Base64.getEncoder().encodeToString(it.jpeg) }
            val calls = session.step(Observation(results, ScreenPrompt.of(screen), jpeg)).toList()
            if (calls.isEmpty() && ++silent > 1) return Outcome(false, "I stopped, but I can't tell if it worked.")
            results = runCalls(calls, screen)
            val next = if (loading) loaded(screen) else readable()
            loading = false
            lastSearch?.let { if (it.app == null) lastSearch = it.copy(app = next.packageName) }
            // A game can change completely without its list of elements changing.
            idle = if (calls.none { it.name == "tap_point" } && next.layout == screen.layout) idle + 1 else 0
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
    ): Done {
        trace(StepLog.asked(call, screen))
        return carryOut(call, screen).also { trace(StepLog.came(call, it.text)) }
    }

    private suspend fun carryOut(
        call: ToolCall,
        screen: ScreenSnapshot,
    ): Done =
        when (val step = tools.parse(call, screen, picture)) {
            is Step.Invalid -> Done(step.reason, isError = true)
            is Step.Finish -> finish(step, screen)
            is Step.Script -> script(step.steps, screen)
            is Step.Note -> Done("Noted.")
            is Step.Say -> Done("Said.").also { user.say(step.text) }
            is Step.Ask -> Done("The user answered: ${user.ask(step.question)}", stopsBatch = true)
            is Step.Wait ->
                Done("Waited.", stopsBatch = true).also {
                    user.working("Waiting for the app")
                    delay(WAIT_MS)
                }
            is Step.Act -> act(step, screen)
        }

    /**
     * Runs steps planned ahead. Each is found on the screen as it is then, and goes through [act] like a single
     * call, so the same checks and questions apply. The first that doesn't fit ends the run.
     */
    private suspend fun script(
        steps: List<ScriptStep>,
        first: ScreenSnapshot,
    ): Done {
        var screen = first
        steps.forEachIndexed { index, planned ->
            if (index > 0) {
                screen = if (loading) loaded(screen) else readable()
                loading = false
            }
            var node = if (planned.needsElement) planned.find(screen) else null
            var looks = 0
            while (planned.needsElement && node == null && looks++ < SCRIPT_LOOKS) {
                delay(LOOK_EVERY_MS)
                screen = readable()
                node = planned.find(screen)
            }
            val stopped = "Did $index of ${steps.size} steps. Step ${index + 1} wasn't done: "
            if (planned.needsElement && node == null) {
                val missing = "no single element says “${planned.target}”."
                return Done(stopped + missing, isError = true)
            }
            val done = runStep(planned, node, screen)
            if (done.isError) return Done(stopped + done.text, isError = true)
        }
        return Done("Did all ${steps.size} steps. Check the new screen.", stopsBatch = true)
    }

    private suspend fun runStep(
        planned: ScriptStep,
        node: UiNode?,
        screen: ScreenSnapshot,
    ): Done {
        val call =
            when (planned.does) {
                ScriptStep.Does.OPEN_APP -> "open_app" to mapOf("name" to JsonPrimitive(planned.target))
                ScriptStep.Does.BACK -> "global_action" to mapOf("key" to JsonPrimitive("back"))
                ScriptStep.Does.SCROLL_DOWN -> "scroll" to mapOf("direction" to JsonPrimitive("down"))
                ScriptStep.Does.SCROLL_UP -> "scroll" to mapOf("direction" to JsonPrimitive("up"))
                ScriptStep.Does.TAP -> "tap_node" to mapOf("node" to JsonPrimitive(node?.id?.index))
                ScriptStep.Does.TYPE, ScriptStep.Does.SEARCH ->
                    "type_text" to
                        mapOf(
                            "node" to JsonPrimitive(node?.id?.index),
                            "text" to JsonPrimitive(planned.text),
                            "press_enter" to JsonPrimitive(planned.does == ScriptStep.Does.SEARCH),
                        )
            }
        val asked = ToolCall("step", call.first, JsonObject(call.second))
        trace(StepLog.asked(asked, screen))
        val done =
            when (val step = tools.parse(asked, screen)) {
                is Step.Act -> act(step, screen)
                is Step.Invalid -> Done(step.reason, isError = true)
                else -> Done("That can't be a step.", isError = true)
            }
        return done.also { trace(StepLog.came(asked, it.text)) }
    }

    /** Ends the task. A success counts only when its proof is really on the screen. */
    private fun finish(
        step: Step.Finish,
        screen: ScreenSnapshot,
    ): Done {
        val end =
            when {
                !step.worked -> Outcome(false, step.summary)
                Evidence.isOn(screen, step.evidence) -> Outcome(true, step.summary)
                ++unproven >= MAX_UNPROVEN -> Outcome(false, UNPROVEN)
                else -> null
            }
        if (end != null) throw Stop(end)
        return Done(
            "Not finished: those words aren't on the newest screen. If the task is done, copy the words that " +
                "show it. If it isn't, carry on, or finish with worked false.",
            isError = true,
        )
    }

    /** The results of a search are easy to miss while they load, and then the same search starts over. */
    private fun repeats(
        step: Step.Act,
        screen: ScreenSnapshot,
    ): Boolean {
        val words = step.search?.trim()?.lowercase() ?: return false
        val app = (step.action as? PhoneAction.OpenLink)?.app ?: screen.packageName
        return lastSearch == Search(words, app)
    }

    private suspend fun act(
        step: Step.Act,
        screen: ScreenSnapshot,
    ): Done {
        if (repeats(step, screen)) {
            lastSearch = null // Said once. A search that is really needed again goes through.
            return Done(
                "Not done: you just searched for that here. Look for the results on the new screen, or wait for " +
                    "them. Search again only if they really aren't there.",
                isError = true,
            )
        }
        if (turnsDials(step.action, screen)) {
            return Done("Not done: the clock's dials start wrong timers. Only set_timer may set one.", isError = true)
        }
        if (step.action is PhoneAction.TypeText && sentOnce.repeatsTyping(step.action, screen)) return resend(screen)
        if (step.action is PhoneAction.Submit && screen.packageName in chats) {
            return Done(NO_ENTER, isError = true)
        }
        val done = work(step, screen)
        if (!done.isError) {
            if (step.action is PhoneAction.OpenChat) sentOnce.chat = step.action.contact
            if (step.action is PhoneAction.SetTimer) {
                timerSet = true
                accepted = "The clock accepted your timer. "
            }
            if (step.action is PhoneAction.SetAlarm) accepted = "The clock accepted your alarm. "
            if (step.action is PhoneAction.OpenLink &&
                step.action.app == Shortcuts.SearchIn.MAPS.app
            ) {
                accepted = "Maps got your request. "
            }
            loading = step.search != null || opens(step.action)
            step.search?.let { lastSearch = Search(it.trim().lowercase(), null) }
        }
        return done
    }

    /** Refuses to send twice. A model that still tries has finished without noticing, so the task ends. */
    private fun resend(screen: ScreenSnapshot): Done {
        if (++resends > 1) {
            val seen = sentOnce.visible(screen)
            throw Stop(Outcome(seen, if (seen) SENT else SENT_UNSEEN))
        }
        return Done(
            "Not done: you already sent that here, and one request sends once. If nothing else is left, finish now " +
                "and give the sent words as proof.",
            isError = true,
        )
    }

    /**
     * Enter runs a search. In a message box it only starts a new line in many apps, so the owner would say yes
     * and nothing would be sent. WhatsApp's own search needs no Enter: there it asks Meta AI instead.
     */
    private fun entersSearch(
        action: PhoneAction,
        screen: ScreenSnapshot,
    ): Boolean {
        val field = (action as? PhoneAction.TypeText)?.let { screen.node(it.target) } ?: return false
        return screen.packageName !in chats && (field.searchKey || SearchWords.matches(field))
    }

    /** A new timer is only ever set by its exact length. Turning dials step by step has started wrong ones. */
    private fun turnsDials(
        action: PhoneAction,
        screen: ScreenSnapshot,
    ): Boolean {
        if (!newTimer || screen.packageName !in clocks) return false
        return when (action) {
            is PhoneAction.Tap -> !timerSet
            is PhoneAction.OnNode, is PhoneAction.Scroll, is PhoneAction.Swipe, is PhoneAction.TapPoint -> true
            else -> false
        }
    }

    private suspend fun work(
        step: Step.Act,
        screen: ScreenSnapshot,
    ): Done {
        user.working(Progress.of(step.action, screen))
        val (done, now) = attempt(step.action, screen)
        if (done.isError) return done
        record(step.action, screen)
        if (opens(step.action)) return Done(opened(step.action), stopsBatch = true)
        if (!step.thenEnter) return done
        if (!entersSearch(step.action, screen)) return Done("Typed. $NO_ENTER", stopsBatch = true)
        val typed = (step.action as? PhoneAction.TypeText)?.text?.trim()
        val field = now?.nodes?.singleOrNull { it.editable && it.focused && !it.secret && it.text.trim() == typed }
        if (now == null || field == null) {
            return Done("Typed, but Enter wasn't pressed. Look at the new screen.", isError = true)
        }
        val enter = attempt(PhoneAction.Submit(field.id), now).first
        if (!enter.isError) pressedEnter()
        return if (enter.isError) {
            Done("Typed, but Enter wasn't pressed. ${enter.text}", isError = true)
        } else {
            Done("Searched. $RESULTS", stopsBatch = true)
        }
    }

    private fun record(
        action: PhoneAction,
        screen: ScreenSnapshot,
    ) {
        val step = RoutineStep.of(action, screen)
        if (step == null) unrepeatable = true else done += step
    }

    private fun pressedEnter() {
        if (!unrepeatable) done[done.lastIndex] = done.last().copy(enter = true)
    }

    /** Performs one action, after a yes if it needs one, and returns the screen that followed. */
    private suspend fun attempt(
        action: PhoneAction,
        screen: ScreenSnapshot,
    ): Pair<Done, ScreenSnapshot?> {
        var batch = phone.perform(action, screen)
        var result = batch.steps.single()
        if (result is StepResult.NeedsConfirmation) {
            val question = result.request.question
            if (refusals.covers(question, screen)) throw Stop(Outcome(false, Refusals.STOPPED))
            if (sentOnce.repeatsSending(screen)) return resend(screen) to null
            val consent = user.confirm(result.request)
            batch = phone.answer(result.request, consent.yes)
            result = batch.steps.single()
            if (!consent.yes) {
                refusals.add(question, screen, consent)?.let { throw Stop(it) }
                return Done(newWish(consent), isError = true) to null
            }
            if (result == StepResult.Done) sentOnce.approved(screen)
        }
        val now = (batch.reading as? Reading.Screen)?.snapshot
        val done =
            when (result) {
                StepResult.Done -> Done("Done.", stopsBatch = now?.layout != screen.layout)
                StepResult.Dropped -> Done("Not done.", isError = true)
                is StepResult.Failed -> Done(result.reason, isError = true)
                is StepResult.Refused -> Done("Not allowed: ${result.reason}", isError = true)
                is StepResult.NeedsConfirmation -> Done("This needs the user's yes.", isError = true)
            }
        return done to now
    }

    private fun newWish(consent: Consent) =
        "Not done: the user answered “${consent.words}”, which isn't a clear yes. If that asks for something, " +
            "do that. Otherwise finish now. Trying the same thing again ends the task."

    private fun opens(action: PhoneAction) =
        when (action) {
            is PhoneAction.OpenChat -> true
            is PhoneAction.OpenApp, is PhoneAction.OpenLink, is PhoneAction.OpenSettings -> true
            is PhoneAction.SetTimer, is PhoneAction.SetAlarm -> true
            else -> false
        }

    private fun opened(action: PhoneAction) =
        when (action) {
            is PhoneAction.SetTimer ->
                "The clock app accepted a timer of ${action.seconds} seconds. Don't set it again. " +
                    "Check that it is on the screen."
            is PhoneAction.SetAlarm ->
                "The clock app accepted the alarm. Don't set it again. Check that it is on the screen."
            is PhoneAction.OpenChat -> "Opened the chat with “${action.name}”. Check the name at the top."
            is PhoneAction.OpenLink -> "Opened. $RESULTS"
            else -> "Done."
        }

    /** Waits until a page that was just opened shows something new and stops moving, within limits. */
    private suspend fun loaded(before: ScreenSnapshot): ScreenSnapshot {
        var last = readable()
        repeat(LOADS) {
            delay(LOAD_EVERY_MS)
            val next = readable()
            if (next.layout == last.layout && next.layout != before.layout) return next
            last = next
        }
        return last
    }

    private fun wordless(screen: ScreenSnapshot) = screen.nodes.count { it.label.isNotBlank() } < FEW_WORDS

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
        val chats = setOf(PhoneAction.OpenChat.APP, "com.whatsapp.w4b")
        val clocks =
            setOf("com.sec.android.app.clockpackage", "com.google.android.deskclock", "com.android.deskclock")
        const val NO_ENTER = "Enter doesn't work here. A search shows its results by itself, and a message needs Send."
        const val SENT = "Sent."
        const val SENT_UNSEEN = "I pressed Send once, but I can't see if it went."
        const val FEW_WORDS = 3
        const val WAIT_MS = 2_000L
        const val SCRIPT_LOOKS = 8
        const val LOOKS = 20
        const val LOADS = 6
        const val LOAD_EVERY_MS = 400L
        const val MAX_UNPROVEN = 3
        const val UNPROVEN = "I tried, but I couldn't see on the screen that it worked."
        const val RESULTS =
            "If the results aren't on the new screen yet, wait for them. Don't search for the same thing again."
        const val LOOK_EVERY_MS = 300L

        /** Enough waits for a long ad, few enough to notice a dead end. */
        const val MAX_IDLE = 8
    }
}
