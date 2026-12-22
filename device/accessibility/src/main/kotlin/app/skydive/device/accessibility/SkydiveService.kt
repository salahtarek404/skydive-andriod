package app.skydive.device.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context.MODE_PRIVATE
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import app.skydive.core.commands.FreshScreen
import app.skydive.core.safety.BlockedApps
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.SafetyGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the rest of the app gets while the accessibility service is on. [scope] ends with it. */
class Connection internal constructor(
    val phone: GatedPhone,
    val pill: StatusPill,
    val box: ConfirmBox,
    val card: AnswerCard,
    val scope: CoroutineScope,
    private val pressHome: () -> Unit,
) {
    /**
     * Leaves Skydive's own screen, which the reader never reads, so the gate has nothing to review.
     * Everything done in other apps goes through [phone].
     */
    fun goHome() = pressHome()
}

/** Hosts the screen reader and the driver. The app reaches them only through the safety gate. */
class SkydiveService : AccessibilityService() {
    private val fresh = FreshScreen()

    override fun onServiceConnected() {
        super.onServiceConnected()
        end()
        val names = AppNames(packageManager)
        // The app's own settings hold the list the user adds to. Read each time, so a change applies at once.
        val blocked =
            BlockedApps {
                getSharedPreferences("settings", MODE_PRIVATE).getStringSet("blocked_apps", emptySet()).orEmpty()
            }
        val gate =
            SafetyGate(
                blockedApps = blocked,
                appName = names::of,
                language = { resources.configuration.locales[0].language },
                clock = SystemClock::uptimeMillis,
            )
        val reader = ScreenReader(this, isBlocked = { blocked.isBlocked(it, names.of(it)) }, appName = names::of)
        val box = ConfirmBox(this)
        val phone = GatedPhone(AccessibilityDriver(this, reader, fresh, asking = { box.open }), gate)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        active.value =
            Connection(
                phone,
                StatusPill(this),
                box,
                AnswerCard(this),
                scope,
            ) { performGlobalAction(GLOBAL_ACTION_HOME) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName?.toString() != packageName) fresh.changed(SystemClock.uptimeMillis())
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        end()
        super.onDestroy()
    }

    private fun end() {
        active.value?.let {
            it.scope.cancel()
            it.pill.remove()
            it.card.remove()
        }
        active.value = null
    }

    companion object {
        private val active = MutableStateFlow<Connection?>(null)

        /** Null while the service is off. */
        val connection: StateFlow<Connection?> = active.asStateFlow()
    }
}
