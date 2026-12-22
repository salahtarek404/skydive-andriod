package app.skydive.android

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.NodeId
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.Rule
import app.skydive.core.safety.SearchWords
import app.skydive.core.safety.StepResult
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
    private val clock: () -> Long = { System.nanoTime() / NANOS_PER_MS },
) {
    /** Steps that took long and why, to find out where a test hangs. */
    private val slow = mutableListOf<String>()

    private class Problem(
        override val message: String,
    ) : Exception(message)

    suspend fun check(app: InstalledApp): AppResult {
        slow.clear()
        val result =
            try {
                AppResult(app, true, (listOf(checkSearchBox(app)) + slow).joinToString(" "))
            } catch (problem: Problem) {
                AppResult(app, false, (listOf(problem.message) + slow).joinToString(" "))
            }
        leave()
        return result
    }

    private suspend fun checkSearchBox(app: InstalledApp): String {
        open(app)
        reachSearch(app)
        val tapped = openSearch(app)
        act(app, "The search box disappeared after tapping “$tapped”.", { it.searchField() }) {
            PhoneAction.TypeText(it, SAMPLE)
        }
        act(app, "The typed text didn't appear.", { it.fieldShowing(SAMPLE) }) { PhoneAction.TypeText(it, "") }
        return "Tapped “$tapped”, then typed and cleared the text."
    }

    private suspend fun open(app: InstalledApp) {
        repeat(TRIES) {
            val step = phone.perform(PhoneAction.OpenApp(app.packageName), anyScreen()).steps.single()
            if (step !is StepResult.Refused || step.rule != Rule.RATE_LIMIT) {
                step.problem()?.let { throw Problem(it) }
                waitFor(app, "The app didn't open.") { it.nodes.isNotEmpty() }
                return
            }
            delay(RATE_PAUSE_MS)
        }
        throw Problem("Too many actions in one minute.")
    }

    /**
     * Apps often reopen on a deeper page or show an ad or a pop-up first. Closes what can be closed
     * and goes back until a search box shows. Never presses Continue, Agree or Allow: those can
     * accept something, so they are the user's to press.
     */
    private suspend fun reachSearch(app: InstalledApp) {
        repeat(MAX_DETOURS) {
            if (appears(app) { it.searchTarget() != null }) return
            val screen = anyScreen()
            val close = screen.closeButton()
            val step =
                when {
                    !app.shows(screen) -> PhoneAction.OpenApp(app.packageName)
                    close != null -> PhoneAction.Tap(close.id)
                    else -> PhoneAction.Global(GlobalKey.BACK)
                }
            // A step that doesn't work out is fine. The next look shows where things stand.
            phone.perform(step, screen)
        }
    }

    private suspend fun appears(
        app: InstalledApp,
        ready: (ScreenSnapshot) -> Boolean,
    ): Boolean {
        repeat(SHORT_LOOKS) {
            val reading = phone.look()
            if (reading is Reading.Screen &&
                app.shows(reading.snapshot) &&
                ready(reading.snapshot)
            ) {
                return true
            }
            delay(LOOK_EVERY_MS)
        }
        return false
    }

    /** Taps until a text field for searching is ready. Always taps at least once. */
    private suspend fun openSearch(app: InstalledApp): String {
        var tapped = ""
        repeat(MAX_TAPS) {
            val failure = if (tapped.isEmpty()) "No search box found." else "No search box after tapping “$tapped”."
            val screen = waitFor(app, failure) { it.searchTarget() != null }
            if (tapped.isNotEmpty() && screen.searchField()?.focused == true) return tapped
            val target = act(app, failure, { it.searchTarget() }) { PhoneAction.Tap(it) }
            tapped = target.label.ifEmpty { target.resourceName }.take(MAX_NAME)
        }
        return tapped
    }

    /**
     * Acts on the element that [pick] finds. If the screen moved in between, the gate refuses,
     * and this looks again and picks from the new screen.
     */
    private suspend fun act(
        app: InstalledApp,
        failure: String,
        pick: (ScreenSnapshot) -> UiNode?,
        action: (NodeId) -> PhoneAction,
    ): UiNode {
        val started = clock()
        var reason = "to see it"
        repeat(TRIES) {
            val screen = waitFor(app, failure) { pick(it) != null }
            val target = checkNotNull(pick(screen))
            val step = phone.perform(action(target.id), screen).steps.single()
            if (step is StepResult.Refused && step.rule in passing) {
                reason = "after “${step.reason}”"
                // The gate allows a limited number of actions a minute, so a long test has to pause.
                delay(if (step.rule == Rule.RATE_LIMIT) RATE_PAUSE_MS else LOOK_EVERY_MS)
            } else {
                val seconds = (clock() - started) / MS_PER_SECOND
                if (seconds >= SLOW_SECONDS) slow += "Slow: waited $seconds s $reason."
                step.problem()?.let { throw Problem(it) }
                return target
            }
        }
        throw Problem("The screen kept moving.")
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
        var last: Reading? = null
        repeat(LOOKS) {
            val reading = phone.look()
            if (reading is Reading.Blocked) throw Problem("${reading.appName} is a protected app.")
            if (reading is Reading.Screen) {
                val screen = reading.snapshot
                if (app.shows(screen) && ready(screen)) return screen
            }
            last = reading
            delay(LOOK_EVERY_MS)
        }
        throw Problem("$failure ${describe(last, app)}")
    }

    /** Best effort. A protected app in front keeps the gate closed, and that is fine here. */
    private suspend fun leave() {
        val reading = phone.look()
        if (reading is Reading.Screen) phone.perform(PhoneAction.Global(GlobalKey.HOME), reading.snapshot)
    }

    companion object {
        const val SAMPLE = "skydive test"
        private const val NANOS_PER_MS = 1_000_000L
        private const val MS_PER_SECOND = 1_000L
        private const val SLOW_SECONDS = 3L
        private const val MAX_TAPS = 3
        private const val TRIES = 8
        private const val RATE_PAUSE_MS = 10_000L
        private val passing = setOf(Rule.STALE_SCREEN, Rule.RATE_LIMIT)
        private const val MAX_DETOURS = 5
        private const val SHORT_LOOKS = 8
        private val closeWords =
            setOf("close", "dismiss", "later", "maybe later", "no thanks", "not now", "skip", "skip ad", "skip ads")
        private const val MAX_NAME = 40
        private const val LOOKS = 24
        private const val LOOK_EVERY_MS = 300L

        /** Some apps open their search in a helper app, such as com.android.settings.intelligence. */
        private fun InstalledApp.shows(screen: ScreenSnapshot) =
            screen.packageName == packageName || screen.packageName.startsWith("$packageName.")

        /** "Voice search" and "Search by image" open something else than a text field. */
        private val otherSearch = Regex("\\b(voice|microphone|mic|image|photo|camera|lens)\\b", RegexOption.IGNORE_CASE)

        private fun ScreenSnapshot.usable(node: UiNode) =
            windows[node.window].packageName == packageName && node.enabled && node.bounds.center in tapArea

        internal fun ScreenSnapshot.searchField(): UiNode? {
            val fields = nodes.filter { it.editable && !it.secret && usable(it) }
            // Once open, many search boxes drop their name. A focused only field on the screen is the one.
            return fields.firstOrNull(SearchWords::matches) ?: fields.singleOrNull { it.focused }
        }

        internal fun ScreenSnapshot.searchButton(): UiNode? =
            nodes
                .filter { !it.editable && usable(it) && clickTarget(it) != null && SearchWords.matches(it) }
                .filterNot { node -> node.labels.any(otherSearch::containsMatchIn) }
                // A visible name beats an id, because every chip in a search bar can carry "search" in its id.
                // Then prefer a real button, and a short name over a long row that only mentions searching.
                .minWithOrNull(
                    compareBy({ !SearchWords.namedIn(it) }, { !it.clickable }, { it.label.length }),
                )

        /** A button that only closes something. The whole name must match, so "Close account" doesn't. */
        internal fun ScreenSnapshot.closeButton(): UiNode? =
            nodes.firstOrNull { node ->
                node.clickable && usable(node) && node.labels.any { it.trim().lowercase() in closeWords }
            }

        internal fun ScreenSnapshot.searchTarget(): UiNode? = searchField() ?: searchButton()

        /**
         * What the last look found, to explain a failure. Holds counts only, never words from the
         * screen, because people share these results.
         */
        internal fun describe(
            reading: Reading?,
            app: InstalledApp,
        ): String {
            if (reading is Reading.Unavailable) return "(${reading.reason})"
            val screen = (reading as? Reading.Screen)?.snapshot ?: return ""
            if (!app.shows(screen)) return "(${screen.packageName} is in front.)"
            val named = screen.nodes.filter(SearchWords::matches)
            val facts =
                listOfNotNull(
                    "${screen.nodes.size} elements",
                    "${screen.nodes.count { it.editable }} text fields",
                    "${named.size} named search, ${named.count { screen.usable(it) }} of them reachable",
                    "${screen.windows.size} windows",
                    "list cut short".takeIf { screen.truncated },
                )
            return facts.joinToString(", ", "(", ")")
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
