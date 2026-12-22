package app.skydive.core.safety

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode

enum class Rule { BLOCKED_APP, PRIVATE_FIELD, RISKY_ACTION, STALE_SCREEN, BOUNDS, RATE_LIMIT, INVALID }

sealed interface Verdict {
    data class Allowed(
        val approval: Approval,
    ) : Verdict

    data class NeedsConfirmation(
        val request: ConfirmationRequest,
    ) : Verdict

    data class Refused(
        val rule: Rule,
        val reason: String,
    ) : Verdict
}

/**
 * Permission to perform one action on one screen. Only [SafetyGate] can create it, and the
 * phone driver accepts nothing else, so no code path can act without passing the gate.
 */
class Approval internal constructor(
    val action: PhoneAction,
    val screen: ScreenSnapshot,
    /** The element that will really be pressed or edited, if the action has one. */
    val target: UiNode?,
) {
    private var used = false

    /** True the first time only. */
    @Synchronized
    fun consume(): Boolean = !used.also { used = true }
}

/** A risky action waiting for the user. [question] is what to show or say. */
class ConfirmationRequest internal constructor(
    val action: PhoneAction,
    val question: String,
    internal val screen: ScreenSnapshot,
    internal val target: UiNode?,
    internal val askedAt: Long,
) {
    internal var open = true
}
