package app.skydive.android

import app.skydive.agent.RoutineStep
import app.skydive.core.commands.ElementFinder
import app.skydive.core.commands.LocalCommand
import app.skydive.core.model.NodeId
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.StepResult
import kotlinx.coroutines.delay

/** Runs typed commands one at a time and stops at the first that can't finish. */
class CommandRunner(
    private val phone: GatedPhone,
    private val apps: List<InstalledApp>,
) {
    /** The last command that worked, for saving as a routine. Null when it couldn't be repeated. */
    var step: RoutineStep? = null
        private set

    /** Returns null when the command worked, or the reason it didn't. */
    suspend fun run(line: String): String? {
        val command = LocalCommand.parse(line) ?: return "I don't know that command."
        return run(command)
    }

    suspend fun run(command: LocalCommand): String? {
        val screen =
            when (val reading = readable()) {
                is Reading.Screen -> reading.snapshot
                is Reading.Blocked -> return "${reading.appName} is a protected app."
                is Reading.Unavailable -> return reading.reason
            }
        return when (val plan = plan(command, screen)) {
            is Plan.Problem -> plan.reason
            is Plan.Act ->
                phone
                    .perform(plan.action, screen)
                    .steps
                    .single()
                    .problem()
                    .also { if (it == null) step = RoutineStep.of(plan.action, screen) }
        }
    }

    private suspend fun readable(): Reading {
        var reading = phone.look()
        repeat(RETRIES) {
            if (reading !is Reading.Unavailable) return reading
            delay(RETRY_MS)
            reading = phone.look()
        }
        return reading
    }

    internal sealed interface Plan {
        data class Act(
            val action: PhoneAction,
        ) : Plan

        data class Problem(
            val reason: String,
        ) : Plan
    }

    internal fun plan(
        command: LocalCommand,
        screen: ScreenSnapshot,
    ): Plan =
        when (command) {
            is LocalCommand.OpenApp ->
                AppCatalog.find(apps, command.name)?.let { Plan.Act(PhoneAction.OpenApp(it.packageName)) }
                    ?: Plan.Problem("I can't find one app called “${command.name}”.")
            is LocalCommand.Press -> Plan.Act(PhoneAction.Global(command.key))
            is LocalCommand.Scroll -> Plan.Act(PhoneAction.Scroll(command.direction))
            is LocalCommand.Tap ->
                on(ElementFinder.byLabel(screen, command.label), "“${command.label}”") { PhoneAction.Tap(it) }
            is LocalCommand.Type ->
                on(ElementFinder.textField(screen), "text field") { PhoneAction.TypeText(it, command.text) }
        }

    private fun on(
        match: ElementFinder.Match,
        what: String,
        action: (NodeId) -> PhoneAction,
    ): Plan =
        when (match) {
            is ElementFinder.Match.One -> Plan.Act(action(match.node.id))
            is ElementFinder.Match.Several -> Plan.Problem("There are ${match.count} matches for $what.")
            ElementFinder.Match.None -> Plan.Problem("There is no $what on this screen.")
        }

    private companion object {
        const val RETRIES = 8
        const val RETRY_MS = 250L
    }
}

/** Why a step didn't happen, in words for the user, or null when it did. */
internal fun StepResult.problem(): String? =
    when (this) {
        StepResult.Done, StepResult.Dropped -> null
        is StepResult.Failed -> reason
        is StepResult.Refused -> reason
        is StepResult.NeedsConfirmation -> "This needs your yes first: ${request.question}"
    }
