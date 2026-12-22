package app.skydive.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ScrollDirection { UP, DOWN, LEFT, RIGHT }

@Serializable
enum class GlobalKey { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS }

/** Everything the agent can ask the phone to do. There is no other way to act on the screen. */
@Serializable
sealed interface PhoneAction {
    /** Actions aimed at one element of one screen. */
    sealed interface OnNode : PhoneAction {
        val target: NodeId
    }

    @Serializable
    data class Tap(
        override val target: NodeId,
    ) : OnNode

    @Serializable
    data class LongPress(
        override val target: NodeId,
    ) : OnNode

    /** Replaces the contents of a field. */
    @Serializable
    data class TypeText(
        override val target: NodeId,
        val text: String,
    ) : OnNode

    /** Presses the keyboard's search, go, send or enter key in a field. */
    @Serializable
    data class Submit(
        override val target: NodeId,
    ) : OnNode

    /** Scrolls [target], or the main list on the screen when it is null. */
    @Serializable
    data class Scroll(
        val direction: ScrollDirection,
        val target: NodeId? = null,
    ) : PhoneAction

    @Serializable
    data class TapPoint(
        val point: Point,
    ) : PhoneAction

    @Serializable
    data class Swipe(
        val from: Point,
        val to: Point,
        val durationMs: Long = 350,
    ) : PhoneAction

    @Serializable
    data class Global(
        val key: GlobalKey,
    ) : PhoneAction

    @Serializable
    data class OpenApp(
        val packageName: String,
    ) : PhoneAction

    @Serializable
    data class OpenLink(
        val uri: String,
    ) : PhoneAction
}
