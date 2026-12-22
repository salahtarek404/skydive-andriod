package app.skydive.android

import app.skydive.agent.AgentBackend
import app.skydive.agent.AgentLoop
import app.skydive.agent.ClockTask
import app.skydive.agent.People
import app.skydive.agent.ToolParser
import app.skydive.core.commands.ClockRequest
import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.device.accessibility.Connection
import app.skydive.device.accessibility.PillMode
import app.skydive.device.voice.Microphone
import app.skydive.device.voice.VoiceIo
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SessionState(
    val running: Boolean = false,
    /** Apps in the current or last self-test. */
    val planned: List<InstalledApp> = emptyList(),
    val current: InstalledApp? = null,
    val results: List<AppResult> = emptyList(),
    val commandLog: List<String> = emptyList(),
    val taskLog: List<String> = emptyList(),
)

/** Runs one job at a time in the service, so it carries on while other apps are in front. */
class Session(
    private val returnToApp: () -> Unit,
    private val voice: VoiceIo,
    private val microphone: Microphone,
    private val people: suspend () -> People,
    private val locked: () -> Boolean,
) {
    private val mutable = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = mutable.asStateFlow()
    private var job: Job? = null
    private var connection: Connection? = null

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
            val user = VoiceUser(times.around(voice), show, ::log, connection.box::ask)
            connection.pill.show("Working on it", ::stop)
            if (fromHome) leaveSkydive(connection)
            val clock = ClockRequest.parse(task)
            val outcome =
                if (clock != null) {
                    ClockTask(connection.phone, user).run(clock)
                } else {
                    val parser = ToolParser(people()) { name -> AppCatalog.find(apps, name)?.packageName }
                    AgentLoop(times.around(backend), connection.phone, user, parser).run(task)
                }
            user.say(outcome.message)
            log(times.summary())
            delay(LAST_WORDS_MS)
        }
        job?.invokeOnCompletion { microphone.close() }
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
        const val UNLOCK_FIRST = "Unlock your phone first, then ask again."
        const val LAST_WORDS_MS = 2_000L
        const val HOME_CHECKS = 10
        const val HOME_CHECK_MS = 200L
    }
}
