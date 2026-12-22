package app.skydive.core.safety

import app.skydive.core.commands.GestureRules
import app.skydive.core.commands.TextRules
import app.skydive.core.model.NodeId
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Point
import app.skydive.core.model.Reading
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import kotlin.math.abs

/**
 * Checks every action before it reaches the screen. The gate never trusts the reason an action
 * was proposed: it only looks at what the action would touch.
 *
 * @param blockedApps apps that are never read or touched
 * @param appName the visible name of a package
 * @param language the phone's language, such as "en"
 * @param clock monotonic milliseconds
 */
class SafetyGate(
    private val blockedApps: BlockedApps,
    private val appName: (String) -> String,
    private val language: () -> String,
    private val clock: () -> Long,
    private val actionsPerMinute: Int = 40,
) {
    private val recent = ArrayDeque<Long>()

    /** What an action touches, worked out once and shared by the checks. */
    private class Aim(
        val action: PhoneAction,
        val target: UiNode? = null,
    )

    private class Refusal(
        val rule: Rule,
        override val message: String,
    ) : Exception(message)

    /**
     * @param action the proposed action
     * @param seen the screen the action was chosen from
     * @param reading the screen as it is now
     */
    @Synchronized
    fun review(
        action: PhoneAction,
        seen: ScreenSnapshot,
        reading: Reading,
    ): Verdict =
        guarded {
            val now = readable(reading)
            val aim = check(action, seen, now)
            val question = question(aim, now)
            if (question != null) {
                Verdict.NeedsConfirmation(ConfirmationRequest(aim.action, question, now, aim.target, clock()))
            } else {
                approve(aim, now)
            }
        }

    /** Performs every check again after the user's answer. A request can be answered once. */
    @Synchronized
    fun answer(
        request: ConfirmationRequest,
        yes: Boolean,
        reading: Reading,
    ): Verdict =
        guarded {
            if (!request.open) refuse(Rule.RISKY_ACTION, "That question was already answered.")
            request.open = false
            if (!yes) refuse(Rule.RISKY_ACTION, "The user said no.")
            // Speech that was already under way when the question appeared isn't an answer to it.
            val waited = clock() - request.askedAt
            if (waited < SHORTEST_ANSWER_MS) refuse(Rule.RISKY_ACTION, "The answer came before the question.")
            if (waited > ANSWER_WINDOW_MS) refuse(Rule.RISKY_ACTION, "The answer came too late.")
            val now = readable(reading)
            val aim = check(request.action, request.screen, now)
            // The question named one risk. A new one needs its own question.
            if (question(aim, now) != request.question) {
                refuse(Rule.STALE_SCREEN, "The screen changed after the question.")
            }
            approve(aim, now)
        }

    /** Removes the contents of a reading when any window on it belongs to a protected app. */
    fun screen(reading: Reading): Reading {
        if (reading !is Reading.Screen) return reading
        val blocked = reading.snapshot.windows.firstOrNull { isBlocked(it.packageName) } ?: return reading
        return Reading.Blocked(blocked.packageName, appName(blocked.packageName))
    }

    private inline fun guarded(block: () -> Verdict): Verdict =
        try {
            block()
        } catch (refusal: Refusal) {
            Verdict.Refused(refusal.rule, refusal.message)
        }

    private fun refuse(
        rule: Rule,
        reason: String,
    ): Nothing = throw Refusal(rule, reason)

    private fun approve(
        aim: Aim,
        now: ScreenSnapshot,
    ): Verdict {
        val time = clock()
        while (recent.isNotEmpty() && time - recent.first() >= MINUTE_MS) recent.removeFirst()
        if (recent.size >= actionsPerMinute) refuse(Rule.RATE_LIMIT, "Too many actions in one minute.")
        recent.addLast(time)
        return Verdict.Allowed(Approval(aim.action, now, aim.target))
    }

    private fun readable(reading: Reading): ScreenSnapshot =
        when (val safe = screen(reading)) {
            is Reading.Screen -> safe.snapshot
            is Reading.Blocked -> refuseBlocked(safe.appName)
            is Reading.Unavailable -> refuse(Rule.STALE_SCREEN, safe.reason)
        }

    private fun isBlocked(packageName: String) = blockedApps.isBlocked(packageName, appName(packageName))

    private fun refuseBlocked(name: String): Nothing =
        refuse(Rule.BLOCKED_APP, "$name is a protected app. Skydive can't read or use it.")

    // ---------- checks that refuse ----------

    private fun check(
        action: PhoneAction,
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ): Aim =
        when (action) {
            is PhoneAction.OnNode -> checkOnNode(action, seen, now)
            is PhoneAction.Scroll -> checkScroll(action, seen, now)
            is PhoneAction.TapPoint -> checkTapPoint(action, seen, now)
            is PhoneAction.Swipe -> checkSwipe(action, seen, now)
            is PhoneAction.Global -> Aim(action)
            is PhoneAction.OpenApp -> {
                if (isBlocked(action.packageName)) refuseBlocked(appName(action.packageName))
                Aim(action)
            }
            is PhoneAction.OpenLink -> {
                if (Links.risk(action.uri) ==
                    Links.Risk.REFUSE
                ) {
                    refuse(Rule.INVALID, "That kind of link isn't allowed.")
                }
                action.app?.let { if (isBlocked(it)) refuseBlocked(appName(it)) }
                Aim(action)
            }
            is PhoneAction.OpenChat -> {
                if (isBlocked(PhoneAction.OpenChat.APP)) refuseBlocked(appName(PhoneAction.OpenChat.APP))
                Aim(action)
            }
            is PhoneAction.OpenSettings -> Aim(action)
            is PhoneAction.SetTimer -> {
                if (action.seconds !in 1..DAY_SECONDS) refuse(Rule.INVALID, "A timer runs from 1 second to 24 hours.")
                Aim(action)
            }
            is PhoneAction.SetAlarm -> {
                if (action.hour !in 0..LAST_HOUR || action.minute !in 0..LAST_MINUTE) {
                    refuse(Rule.INVALID, "That isn't a time of day.")
                }
                Aim(action)
            }
        }

    private fun checkOnNode(
        action: PhoneAction.OnNode,
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ): Aim {
        val node = locate(action.target, seen, now)
        val target =
            when (action) {
                is PhoneAction.Tap -> now.clickTarget(node) ?: node
                is PhoneAction.LongPress -> now.longClickTarget(node) ?: node
                is PhoneAction.TypeText, is PhoneAction.Submit -> node
            }
        if (!target.enabled) refuse(Rule.INVALID, "That control is turned off.")
        when (action) {
            is PhoneAction.TypeText -> {
                if (target.secret) refusePrivate()
                if (!target.editable) refuse(Rule.INVALID, "That isn't a text field.")
                TextRules.error(action.text)?.let { refuse(Rule.INVALID, it) }
            }
            is PhoneAction.Submit -> {
                if (target.secret) refusePrivate()
                if (!target.editable) refuse(Rule.INVALID, "That isn't a text field.")
            }
            is PhoneAction.Tap, is PhoneAction.LongPress ->
                GestureRules.tapError(target.bounds.center, now.tapArea)?.let { refuse(Rule.BOUNDS, it) }
        }
        val current =
            when (action) {
                is PhoneAction.Tap -> action.copy(target = target.id)
                is PhoneAction.LongPress -> action.copy(target = target.id)
                is PhoneAction.TypeText -> action.copy(target = target.id)
                is PhoneAction.Submit -> action.copy(target = target.id)
            }
        return Aim(current, target)
    }

    private fun refusePrivate(): Nothing =
        refuse(
            Rule.PRIVATE_FIELD,
            "That is a private field. Skydive never types or reads passwords, PINs, cards or codes.",
        )

    private fun checkScroll(
        action: PhoneAction.Scroll,
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ): Aim {
        val id = action.target ?: return Aim(action)
        val node = locate(id, seen, now)
        if (!node.scrollable) refuse(Rule.INVALID, "That can't be scrolled.")
        return Aim(action.copy(target = node.id), node)
    }

    private fun checkTapPoint(
        action: PhoneAction.TapPoint,
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ): Aim {
        requireSameLayout(seen, now)
        GestureRules.tapError(action.point, now.tapArea)?.let { refuse(Rule.BOUNDS, it) }
        val target = pressedAt(action.point, now)
        if (target?.enabled == false) refuse(Rule.INVALID, "That control is turned off.")
        return Aim(action, target)
    }

    private fun checkSwipe(
        action: PhoneAction.Swipe,
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ): Aim {
        requireSameLayout(seen, now)
        GestureRules.swipeError(action, now.swipeArea)?.let { refuse(Rule.BOUNDS, it) }
        return Aim(action, pressedAt(action.from, now))
    }

    private fun locate(
        id: NodeId,
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ): UiNode {
        val old = seen.node(id) ?: refuse(Rule.STALE_SCREEN, "That element is from an earlier screen.")
        return TargetMatcher.find(old, seen, now) ?: refuse(Rule.STALE_SCREEN, "That element moved or is gone.")
    }

    private fun requireSameLayout(
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ) {
        if (seen.id != now.id && seen.layout != now.layout) refuse(Rule.STALE_SCREEN, "The screen changed.")
    }

    private fun pressedAt(
        point: Point,
        screen: ScreenSnapshot,
    ): UiNode? = screen.nodesAt(point).firstOrNull { it.clickable || it.longClickable || it.editable }

    // ---------- checks that ask ----------

    /** The question to ask first, or null when the action can go ahead. */
    private fun question(
        aim: Aim,
        now: ScreenSnapshot,
    ): String? =
        when (val action = aim.action) {
            is PhoneAction.Tap -> labelQuestion(aim.target, now)
            is PhoneAction.LongPress, is PhoneAction.TapPoint -> pressQuestion(aim.target, now)
            is PhoneAction.TypeText, is PhoneAction.Global -> null
            is PhoneAction.OpenApp, is PhoneAction.OpenChat -> null
            is PhoneAction.Submit -> submitQuestion(aim.target)
            is PhoneAction.Scroll -> null
            is PhoneAction.OpenSettings, is PhoneAction.SetTimer, is PhoneAction.SetAlarm -> null
            is PhoneAction.Swipe -> swipeQuestion(action, aim.target, now)
            is PhoneAction.OpenLink ->
                if (Links.risk(action.uri) == Links.Risk.ASK) "Open the link ${action.uri.take(MAX_NAME)}?" else null
        }

    /**
     * Some apps don't say that a labelled item can be tapped, so a finger touches it. What matters then is
     * the button under that spot, or the words on the item when there is no button.
     */
    private fun labelQuestion(
        target: UiNode?,
        now: ScreenSnapshot,
    ): String? {
        if (target == null || pressable(target)) return pressQuestion(target, now)
        val spot = target.bounds.center
        return when {
            now.windowAt(spot) != target.window || isUnnamed(target) -> NO_NAME
            else -> pressedAt(spot, now)?.let { pressQuestion(it, now) } ?: namedQuestion(target, now)
        }
    }

    private fun pressable(node: UiNode) = node.clickable || node.longClickable || node.editable

    private fun pressQuestion(
        target: UiNode?,
        now: ScreenSnapshot,
    ): String? = if (target == null || !pressable(target)) NO_NAME else namedQuestion(target, now)

    private fun namedQuestion(
        target: UiNode,
        now: ScreenSnapshot,
    ): String? {
        val name = target.label.take(MAX_NAME)
        val owner = now.windows[target.window].packageName
        return when {
            owner in consentApps -> "Tap “$name” on this system request?"
            // Tapping a field only moves the cursor there.
            target.editable -> null
            SearchRow.isClearButton(target, now) -> null
            riskOf(target) != null -> "Tap “${name.ifEmpty { readableResource(target) }}”?"
            isUnnamed(target) && !SearchRow.holds(target, now) -> "Tap a button that has no name?"
            target.labels.any(RiskWords::isConsent) && mentionsRisk(now, target.window) ->
                "Tap “$name” on a screen that mentions “${riskyMention(now, target.window)}”?"
            // Risk words can't be recognized in this language, so every named button is a question.
            language() !in RiskWords.languages && target.role != Role.FIELD -> "Tap “$name”?"
            else -> null
        }
    }

    private fun riskOf(node: UiNode): String? =
        node.labels.firstNotNullOfOrNull(RiskWords::find)
            ?: RiskWords.findInResource(node.resourceName)
            ?: node.childResourceNames.firstNotNullOfOrNull(RiskWords::findInResource)

    /** True for an icon whose label and resource name say nothing about what it does. */
    private fun isUnnamed(node: UiNode): Boolean {
        if (node.labels.any { Words.of(it).isNotEmpty() }) return false
        val names = (node.childResourceNames + node.resourceName).flatMap(Words::ofResource)
        return names.map { it.trimEnd(Char::isDigit) }.none { it !in emptyNames && it.length > 1 }
    }

    private fun readableResource(node: UiNode) =
        (listOf(node.resourceName) + node.childResourceNames)
            .firstOrNull { RiskWords.findInResource(it) != null }
            .orEmpty()
            .let(Words::ofResource)
            .joinToString(" ")

    private fun riskyMention(
        screen: ScreenSnapshot,
        window: Int,
    ): String? =
        screen.nodes
            .filter { it.window == window }
            .firstNotNullOfOrNull { node -> node.labels.firstNotNullOfOrNull(RiskWords::find) }

    private fun mentionsRisk(
        screen: ScreenSnapshot,
        window: Int,
    ) = riskyMention(screen, window) != null

    /** Enter is only routine in a search or address box. Anywhere else it can send or submit. */
    private fun submitQuestion(target: UiNode?): String? {
        if (target != null && (target.searchKey || SearchWords.matches(target)) && riskOf(target) == null) return null
        val name = target?.label.orEmpty()
        val contents = target?.text.orEmpty()
        return when {
            name.isNotEmpty() -> "Press Enter in “${name.take(MAX_NAME)}”?"
            contents.isNotEmpty() -> "Press Enter after “${contents.take(MAX_NAME)}”? It could send it."
            else -> "Press Enter in a text field that has no name?"
        }
    }

    /** Up and down swipes scroll. A sideways swipe on an item often deletes, archives or pays. */
    private fun swipeQuestion(
        action: PhoneAction.Swipe,
        target: UiNode?,
        now: ScreenSnapshot,
    ): String? {
        val sideways = abs(action.to.x - action.from.x) > abs(action.to.y - action.from.y)
        val touched = now.nodesAt(action.from) + now.nodesAt(action.to)
        val risk = touched.firstNotNullOfOrNull(::riskOf)
        return when {
            risk != null -> "Swipe on “$risk”?"
            touched.isEmpty() -> "Swipe on an area that has no name?"
            sideways && target != null -> "Swipe sideways on “${target.label.take(MAX_NAME)}”?"
            else -> null
        }
    }

    private companion object {
        const val SHORTEST_ANSWER_MS = 600L
        const val ANSWER_WINDOW_MS = 18_000L
        const val MINUTE_MS = 60_000L
        const val MAX_NAME = 60
        const val NO_NAME = "Tap a spot that has no name?"
        const val DAY_SECONDS = 24 * 60 * 60
        const val LAST_HOUR = 23
        const val LAST_MINUTE = 59

        /** Permission, install and uninstall dialogs. Every button on them is a decision for the user. */
        val consentApps =
            setOf(
                "com.google.android.permissioncontroller",
                "com.android.permissioncontroller",
                "com.google.android.packageinstaller",
                "com.android.packageinstaller",
                "com.android.vpndialogs",
                "com.android.credentialmanager",
            )

        val emptyNames =
            setOf(
                "button",
                "btn",
                "icon",
                "image",
                "img",
                "view",
                "container",
                "layout",
                "item",
                "action",
                "root",
                "content",
                "frame",
                "wrapper",
                "row",
                "cell",
                "widget",
                "imageview",
                "imagebutton",
                "fab",
                "primary",
                "secondary",
                "text",
                "id",
                "start",
                "end",
                "left",
                "right",
                "top",
                "bottom",
                "main",
                "custom",
            )
    }
}
