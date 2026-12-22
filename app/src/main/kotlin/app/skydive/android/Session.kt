package app.skydive.android

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.device.accessibility.Connection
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
)

/** Runs one job at a time in the service, so it carries on while other apps are in front. */
class Session(
    private val returnToApp: () -> Unit,
) {
    private val mutable = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = mutable.asStateFlow()
    private var job: Job? = null

    fun stop() {
        job?.cancel()
    }

    fun test(
        connection: Connection,
        apps: List<InstalledApp>,
    ) = start(connection) {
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

    private fun start(
        connection: Connection,
        work: suspend () -> Unit,
    ) {
        if (job?.isActive == true) return
        mutable.update { it.copy(running = true) }
        job =
            connection.scope.launch {
                try {
                    connection.pill.show("Starting", ::stop)
                    leaveSkydive(connection)
                    work()
                } finally {
                    withContext(NonCancellable) {
                        mutable.update { it.copy(running = false, current = null) }
                        connection.pill.hide()
                        returnToApp()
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
        const val HOME_CHECKS = 10
        const val HOME_CHECK_MS = 200L
    }
}
