package app.skydive.agent

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.NodeId
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.ScreenSnapshot

/** Says in a few words what an action does. */
internal object Progress {
    private const val MAX_NAME = 30

    fun of(
        action: PhoneAction,
        screen: ScreenSnapshot,
    ): String =
        when (action) {
            is PhoneAction.Tap -> "Tapping" + name(action.target, screen)
            is PhoneAction.LongPress -> "Holding" + name(action.target, screen)
            is PhoneAction.TypeText -> "Typing"
            is PhoneAction.Submit -> "Pressing Enter"
            is PhoneAction.Scroll, is PhoneAction.Swipe -> "Scrolling"
            is PhoneAction.TapPoint -> "Tapping"
            is PhoneAction.Global -> if (action.key == GlobalKey.BACK) "Going back" else "Moving around"
            is PhoneAction.OpenApp -> "Opening an app"
            is PhoneAction.OpenLink -> "Opening the results"
            is PhoneAction.OpenChat -> "Opening the chat"
            is PhoneAction.OpenSettings -> "Opening settings"
            is PhoneAction.SetTimer -> "Setting a timer"
            is PhoneAction.SetAlarm -> "Setting an alarm"
        }

    private fun name(
        id: NodeId,
        screen: ScreenSnapshot,
    ): String {
        val label = screen.node(id)?.label.orEmpty()
        return if (label.isEmpty()) "" else " “${label.take(MAX_NAME)}”"
    }
}
