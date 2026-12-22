package app.skydive.android

import android.util.Log
import app.skydive.agent.AgentBackend
import app.skydive.agent.AgentLoop
import app.skydive.agent.ClockTask
import app.skydive.agent.Outcome
import app.skydive.agent.People
import app.skydive.agent.RoutineStep
import app.skydive.agent.RoutineTask
import app.skydive.agent.ToolParser
import app.skydive.core.commands.ClockRequest
import app.skydive.core.commands.InstantCommand
import app.skydive.core.commands.LocalCommand
import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.safety.ScreenRecording
import app.skydive.device.accessibility.Connection
import app.skydive.device.accessibility.PillMode
import app.skydive.device.voice.Microphone
import app.skydive.device.voice.VoiceIo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class SessionState(
    val running: Boolean = false,
    /** Apps in the current or last self-test. */
    val planned: List<InstalledApp> = emptyList(),
    val current: InstalledApp? = null,
    val results: List<AppResult> = emptyList(),
    val commandLog: List<String> = emptyList(),
    val taskLog: List<String> = emptyList(),
    /** True when the last task can be saved as a routine. */
    val canSave: Boolean = false,
    /** A screen recorded for the safety tests, waiting to be shared. */
    val recording: String? = null,
)

/** Runs one job at a time in the service, so it carries on while other apps are in front. */
class Session(
    private val returnToApp: () -> Unit,
    private val voice: VoiceIo,
    private val microphone: Microphone,
    private val people: suspend () -> People,
    private val locked: () -> Boolean,
    private val routines: Routines,
) {
    private val mutable = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = mutable.asStateFlow()
    private var job: Job? = null
    private var connection: Connection? = null
    private var lastSteps: List<RoutineStep>? = null

    /** Saves what the last task did under [name]. Returns what to tell the owner. */
    fun save(name: String): String {
        val steps = lastSteps ?: return "There's no task I can save. Finish one that opens or taps things first."
        routines.save(name, steps)
        return "Saved. Say “$name” to run it."
    }

    /** Takes the bar off the screen at once, then ends the work. */
    fun stop() {
        val stopped = job?.takeIf { it.isActive } ?: return
        stopped.cancel()
        connection?.let { it.scope.launch { it.pill.hide() } }
    }

    fun test(
        connection: Connection,
        apps: List<InstalledApp>,
    ) = start(connection) {
        leaveSkydive(connection)
        mutable.update { it.copy(planned = apps, results = emptyList()) }
        val test = SelfTest(connection.phone)
        apps.forEachIndexed { index, app ->
            mutable.update { it.copy(current = app) }
            connection.pill.show("Testing ${app.name} (${index + 1} of ${apps.size})", ::stop)
            val result = test.check(app)
            mutable.update { it.copy(results = it.results + result) }
        }
    }

    fun commands(
        connection: Connection,
        lines: List<String>,
        apps: List<InstalledApp>,
    ) = start(connection) {
        leaveSkydive(connection)
        mutable.update { it.copy(commandLog = emptyList()) }
        val runner = CommandRunner(connection.phone, apps)
        for (line in lines) {
            connection.pill.show(line, ::stop)
            val problem = runner.run(line)
            mutable.update {
                it.copy(
                    commandLog =
                        it.commandLog + if (problem == null) "✓ $line" else "✗ $line: $problem",
                )
            }
            if (problem != null) break
        }
    }

    /** Waits for the owner to open a screen, then records it without its personal words. */
    fun record(connection: Connection) =
        start(connection) {
            leaveSkydive(connection)
            mutable.update { it.copy(recording = null) }
            repeat(RECORD_SECONDS) { second ->
                connection.pill.show("Open a screen. Recording in ${RECORD_SECONDS - second}", ::stop)
                delay(SECOND_MS)
            }
            val words =
                when (val reading = connection.phone.look()) {
                    is Reading.Screen -> ScreenRecording.of(reading.snapshot).encode()
                    is Reading.Blocked -> "${reading.appName} is protected, so nothing was recorded."
                    is Reading.Unavailable -> reading.reason
                }
            mutable.update { it.copy(recording = words) }
        }

    /** Runs one task with the AI. With no [text], listens for the task first. */
    fun task(
        connection: Connection,
        text: String?,
        backend: AgentBackend,
        apps: List<InstalledApp>,
        /** Start from the home screen. Otherwise the task starts in whatever app is in front. */
        fromHome: Boolean = true,
    ) {
        if (job?.isActive == true) return
        // Android only allows listening over other apps when it starts while Skydive is in front, so this
        // happens now, before the screen that asked for it closes.
        microphone.open()
        start(connection, returnAfter = false) {
            mutable.update { it.copy(taskLog = emptyList()) }
            val show: suspend (String, PillMode) -> Unit = { words, mode -> connection.pill.show(words, ::stop, mode) }
            val task = text ?: VoiceUser(voice, show, ::log).task() ?: return@start
            log("“$task”")
            // The lock screen is the owner's to open, and nothing is sent to the AI while it is up.
            if (locked()) {
                VoiceUser(voice, show, ::log).say(UNLOCK_FIRST)
                delay(LAST_WORDS_MS)
                return@start
            }
            val times = TaskTimes()
            val user =
                VoiceUser(times.around(voice), show, ::log, connection.box::ask, connection.box::morningOrEvening)
            val name = InstantCommand.saveAs(task)
            if (name != null) {
                user.say(save(name))
                delay(LAST_WORDS_MS)
                return@start
            }
            connection.pill.show("Working on it", ::stop)
            // What was done before stays saveable only until something new is done.
            if (InstantCommand.names(task).none { routines.named(it) != null }) forget()
            if (fromHome) leaveSkydive(connection)
            val routine = InstantCommand.names(task).firstNotNullOfOrNull(routines::named)
            val instant = InstantCommand.parse(task)?.takeIf { exact(it, apps) }
            val clock = ClockRequest.parse(task)
            val halfless = ClockRequest.halfless(task)
            val outcome =
                when {
                    routine != null -> RoutineTask(connection.phone, user).run(routine)
                    instant != null -> instantly(CommandRunner(connection.phone, apps), instant)
                    clock != null -> timed(ClockTask(connection.phone, user).run(clock), clock)
                    halfless != null -> alarm(connection, user, halfless)
                    else -> {
                        val parser =
                            ToolParser(people(), { AppCatalog.near(apps, it) }) { app ->
                                AppCatalog.find(apps, app)?.packageName
                            }
                        val loop = AgentLoop(times.around(backend), connection.phone, user, parser, trace = ::traceStep)
                        loop.run(task).also { if (it.finished) keep(loop.routine()) }
                    }
                }
            // An answer too long for the pill gets its own card, which stays until the owner closes it.
            // So does a failure: a message that vanishes leaves no clue why nothing happened.
            val report = !outcome.finished || outcome.message.isReport()
            if (report) connection.card.show(outcome.message)
            user.say(outcome.message)
            log(times.summary())
            delay(LAST_WORDS_MS)
            if (report) return@start
            if (routine == null && outcome.finished && lastSteps != null) offerToSave(connection, user, show)
        }
        job?.invokeOnCompletion { microphone.close() }
    }

    /** Debug builds only: the words on buttons can be private, so a release keeps no record of them. */
    private fun traceStep(line: String) {
        if (BuildConfig.DEBUG) Log.d("SkydiveSteps", line)
    }

    private fun String.isReport() = length > REPORT_CHARS || '\n' in this

    private fun forget() = keep(null)

    private fun keep(steps: List<RoutineStep>?) {
        lastSteps = steps
        mutable.update { it.copy(canSave = steps != null) }
    }

    /** An app is only opened without the AI when the owner said its whole name. */
    private fun exact(
        command: LocalCommand,
        apps: List<InstalledApp>,
    ) = command !is LocalCommand.OpenApp || apps.any { it.name.equals(command.name, ignoreCase = true) }

    private suspend fun instantly(
        runner: CommandRunner,
        command: LocalCommand,
    ): Outcome {
        val problem = runner.run(command)
        keep(runner.step?.let(::listOf))
        return Outcome(problem == null, problem ?: "Done.")
    }

    /** Asks "AM or PM?" itself, which is quicker than the AI and costs nothing. */
    private suspend fun alarm(
        connection: Connection,
        user: VoiceUser,
        halfless: ClockRequest.Halfless,
    ): Outcome {
        val action =
            user.halfOfDay(halfless.question, halfless::answered)
                ?: return Outcome(false, "I didn't set it. Say the time with AM or PM.")
        return timed(ClockTask(connection.phone, user).run(action), action)
    }

    private fun timed(
        outcome: Outcome,
        action: PhoneAction,
    ): Outcome {
        if (outcome.finished) keep(listOf(RoutineStep(action, "")))
        return outcome
    }

    /**
     * Keeps a Save button up for a moment after a task that can be repeated. The microphone only listens once it
     * is tapped, for the routine's name.
     */
    private suspend fun offerToSave(
        connection: Connection,
        user: VoiceUser,
        show: suspend (String, PillMode) -> Unit,
    ) {
        val tapped = CompletableDeferred<Unit>()
        connection.pill.show("Save this as a routine?", ::stop, PillMode.TALKING) { tapped.complete(Unit) }
        withTimeoutOrNull(OFFER_MS) { tapped.await() } ?: return
        user.say("What should I call it?")
        val name = VoiceUser(voice, show, ::log).task() ?: return
        user.say(save(InstantCommand.plain(name)))
        delay(LAST_WORDS_MS)
    }

    private fun log(line: String) = mutable.update { it.copy(taskLog = it.taskLog + line) }

    private fun start(
        connection: Connection,
        returnAfter: Boolean = true,
        work: suspend () -> Unit,
    ) {
        if (job?.isActive == true) return
        this.connection = connection
        mutable.update { it.copy(running = true) }
        job =
            connection.scope.launch {
                try {
                    connection.card.hide()
                    connection.pill.show("Starting", ::stop)
                    work()
                } finally {
                    withContext(NonCancellable) {
                        mutable.update { it.copy(running = false, current = null) }
                        connection.pill.hide()
                        if (returnAfter) returnToApp()
                    }
                }
            }
    }

    /** Skydive never reads its own screen, so it steps aside before the first look. */
    private suspend fun leaveSkydive(connection: Connection) {
        connection.goHome()
        repeat(HOME_CHECKS) {
            val reading = connection.phone.look()
            if (reading is Reading.Screen) {
                connection.phone.perform(PhoneAction.Global(GlobalKey.HOME), reading.snapshot)
                return
            }
            delay(HOME_CHECK_MS)
        }
    }

    private companion object {
        const val REPORT_CHARS = 120
        const val UNLOCK_FIRST = "Unlock your phone first, then ask again."
        const val RECORD_SECONDS = 8
        const val SECOND_MS = 1_000L
        const val OFFER_MS = 6_000L
        const val LAST_WORDS_MS = 2_000L
        const val HOME_CHECKS = 10
        const val HOME_CHECK_MS = 200L
    }
}
