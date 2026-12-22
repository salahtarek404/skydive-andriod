package app.skydive.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ScrollDirection { UP, DOWN, LEFT, RIGHT }

@Serializable
enum class GlobalKey { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS }

/** Settings pages that can be opened directly. Pages that weaken the phone's protection aren't here. */
@Serializable
enum class SettingsPage {
    MAIN,
    WIFI,
    BLUETOOTH,
    DISPLAY,
    SOUND,
    STORAGE,
    BATTERY,
    APPS,
    LOCATION,
    DATE,
    LANGUAGE,
    ABOUT,
}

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

    /** Opens [uri] in the app called [app], or in the phone's usual one when it is null. */
    @Serializable
    data class OpenLink(
        val uri: String,
        val app: String? = null,
    ) : PhoneAction

    /** Opens the WhatsApp chat with [name]. [contact] is that person's row in the phone's own contacts. */
    @Serializable
    data class OpenChat(
        val contact: Long,
        val name: String,
    ) : PhoneAction {
        companion object {
            const val APP = "com.whatsapp"
        }
    }

    @Serializable
    data class OpenSettings(
        val page: SettingsPage,
    ) : PhoneAction

    /** Starts a countdown in the phone's clock app. */
    @Serializable
    data class SetTimer(
        val seconds: Int,
    ) : PhoneAction

    /** Sets an alarm for the next time it is [hour]:[minute], on the 24-hour clock. */
    @Serializable
    data class SetAlarm(
        val hour: Int,
        val minute: Int,
    ) : PhoneAction
}
