package app.skydive.android

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.SearchWords
import kotlinx.coroutines.delay

data class AppResult(
    val app: InstalledApp,
    val passed: Boolean,
    val detail: String,
)

/**
 * The Phase 0 check: can Skydive tap and type in a real app? It uses the app's own search box,
 * never presses Enter, and clears what it typed. Every step goes through the safety gate.
 */
class SelfTest(
    private val phone: GatedPhone,
) {
    private class Problem(
        override val message: String,
    ) : Exception(message)

    suspend fun check(app: InstalledApp): AppResult {
        val result =
            try {
                AppResult(app, true, checkSearchBox(app))
            } catch (problem: Problem) {
                AppResult(app, false, problem.message)
            }
        leave()
        return result
    }

    private suspend fun checkSearchBox(app: InstalledApp): String {
        open(app)
        val tapped = openSearch(app)
        val screen = waitFor(app, "The search box disappeared.") { it.searchField() != null }
        act(PhoneAction.TypeText(checkNotNull(screen.searchField()).id, SAMPLE), screen)
        val typed = waitFor(app, "The typed text didn't appear.") { it.fieldShowing(SAMPLE) != null }
        act(PhoneAction.TypeText(checkNotNull(typed.fieldShowing(SAMPLE)).id, ""), typed)
        return "Tapped “$tapped”, then typed and cleared the text."
    }

    private suspend fun open(app: InstalledApp) {
        act(PhoneAction.OpenApp(app.packageName), anyScreen())
        waitFor(app, "The app didn't open.") { it.nodes.isNotEmpty() }
    }

    /** Taps until a text field for searching is ready. Always taps at least once. */
    private suspend fun openSearch(app: InstalledApp): String {
        var tapped: String? = null
        repeat(MAX_TAPS) {
            val screen = waitFor(app, "No search box found.") { it.searchField() != null || it.searchButton() != null }
            val field = screen.searchField()
            if (field?.focused == true && tapped != null) return checkNotNull(tapped)
            val target = field ?: checkNotNull(screen.searchButton())
            act(PhoneAction.Tap(target.id), screen)
            tapped = target.label.ifEmpty { target.resourceName }.take(MAX_NAME)
        }
        return tapped ?: throw Problem("No search box found.")
    }

    private suspend fun act(
        action: PhoneAction,
        screen: ScreenSnapshot,
    ) {
        val problem =
            phone
                .perform(action, screen)
                .steps
                .single()
                .problem()
        if (problem != null) throw Problem(problem)
    }

    private suspend fun anyScreen(): ScreenSnapshot {
        repeat(LOOKS) {
            when (val reading = phone.look()) {
                is Reading.Screen -> return reading.snapshot
                is Reading.Blocked -> throw Problem("${reading.appName} is a protected app.")
                is Reading.Unavailable -> delay(LOOK_EVERY_MS)
            }
        }
        throw Problem("The screen can't be read.")
    }

    private suspend fun waitFor(
        app: InstalledApp,
        failure: String,
        ready: (ScreenSnapshot) -> Boolean,
    ): ScreenSnapshot {
        var seen = ""
        repeat(LOOKS) {
            when (val reading = phone.look()) {
                is Reading.Screen -> {
                    seen = reading.snapshot.packageName
                    if (seen == app.packageName && ready(reading.snapshot)) return reading.snapshot
                }
                is Reading.Blocked -> throw Problem("${reading.appName} is a protected app.")
                is Reading.Unavailable -> Unit
            }
            delay(LOOK_EVERY_MS)
        }
        throw Problem(if (seen.isEmpty() || seen == app.packageName) failure else "$failure $seen is in front.")
    }

    /** Best effort. A protected app in front keeps the gate closed, and that is fine here. */
    private suspend fun leave() {
        val reading = phone.look()
        if (reading is Reading.Screen) phone.perform(PhoneAction.Global(GlobalKey.HOME), reading.snapshot)
    }

    companion object {
        const val SAMPLE = "skydive test"
        private const val MAX_TAPS = 3
        private const val MAX_NAME = 40
        private const val LOOKS = 24
        private const val LOOK_EVERY_MS = 300L

        private fun ScreenSnapshot.usable(node: UiNode) =
            windows[node.window].packageName == packageName && node.enabled && node.bounds.center in tapArea

        internal fun ScreenSnapshot.searchField(): UiNode? {
            val fields = nodes.filter { it.editable && !it.secret && usable(it) }
            // Once open, many search boxes drop their name. A focused only field on the screen is the one.
            return fields.firstOrNull(SearchWords::matches) ?: fields.singleOrNull { it.focused }
        }

        internal fun ScreenSnapshot.searchButton(): UiNode? {
            val named =
                nodes.filter {
                    !it.editable &&
                        usable(
                            it,
                        ) &&
                        clickTarget(it) != null &&
                        SearchWords.matches(it)
                }
            // Prefer a real search box or icon over a long row that only mentions searching.
            return named.filter { it.clickable }.minByOrNull { it.label.length }
                ?: named.minByOrNull { it.label.length }
        }

        internal fun ScreenSnapshot.fieldShowing(text: String): UiNode? =
            nodes.firstOrNull { it.editable && !it.secret && it.text.trim().equals(text, ignoreCase = true) }

        /** Common apps with a search box, in the order they are offered. */
        private val known =
            listOf(
                "com.android.settings",
                "com.android.chrome",
                "com.google.android.youtube",
                "com.google.android.apps.maps",
                "com.android.vending",
                "com.google.android.contacts",
                "com.samsung.android.app.contacts",
                "com.android.contacts",
                "com.google.android.apps.messaging",
                "com.samsung.android.messaging",
                "com.google.android.gm",
                "com.google.android.apps.docs",
                "com.google.android.keep",
                "com.google.android.calendar",
                "com.google.android.apps.nbu.files",
                "com.google.android.documentsui",
                "com.sec.android.app.myfiles",
                "com.sec.android.app.sbrowser",
                "org.mozilla.firefox",
                "com.microsoft.emmx",
                "com.spotify.music",
                "com.whatsapp",
                "org.telegram.messenger",
            )

        fun candidates(apps: List<InstalledApp>): List<InstalledApp> =
            known.mapNotNull { name -> apps.firstOrNull { it.packageName == name } }
    }
}
