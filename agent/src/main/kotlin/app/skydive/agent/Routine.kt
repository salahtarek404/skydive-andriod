package app.skydive.agent

import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** How to find an element again on a later screen: by what it is called, never by where it was. */
@Serializable
data class Target(
    val role: Role,
    val label: String,
    val resourceName: String,
) {
    /** The one element of [app] that fits, or null when none or several do. */
    fun find(
        screen: ScreenSnapshot,
        app: String,
    ): UiNode? =
        screen.nodes.singleOrNull {
            screen.windows[it.window].packageName == app && of(it) == this
        }

    companion object {
        fun of(node: UiNode) = Target(node.role, node.label, node.resourceName)
    }
}

/** One thing a finished task did. [app] was in front when it was done. */
@Serializable
data class RoutineStep(
    val action: PhoneAction,
    val app: String,
    val target: Target? = null,
    /** Enter was pressed after typing. */
    val enter: Boolean = false,
) {
    companion object {
        /** Null when the step couldn't be found again for certain, such as a tap on a spot or a nameless button. */
        fun of(
            action: PhoneAction,
            screen: ScreenSnapshot,
            enter: Boolean = false,
        ): RoutineStep? {
            if (action is PhoneAction.TapPoint || action is PhoneAction.Swipe) return null
            val id =
                when (action) {
                    is PhoneAction.OnNode -> action.target
                    is PhoneAction.Scroll -> action.target
                    else -> null
                } ?: return RoutineStep(action, screen.packageName)
            val node = screen.node(id) ?: return null
            if (node.secret || (node.label.isBlank() && node.resourceName.isBlank())) return null
            val app = screen.windows[node.window].packageName
            val target = Target.of(node)
            if (target.find(screen, app) == null) return null
            return RoutineStep(action, app, target, enter)
        }
    }
}

@Serializable
data class Routine(
    val name: String,
    val steps: List<RoutineStep>,
) {
    fun isCalled(words: String) = key(words) == key(name)

    companion object {
        private fun key(name: String) = name.lowercase().filter(Char::isLetterOrDigit)

        fun encode(routines: List<Routine>): String = Json.encodeToString(routines)

        /** Saved text that can't be read any more counts as no routines. */
        fun decode(text: String): List<Routine> =
            try {
                Json.decodeFromString(text)
            } catch (_: SerializationException) {
                emptyList()
            }
    }
}
