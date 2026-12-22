package app.skydive.core.model

import kotlinx.serialization.Serializable

/** An element id. It names the screen it came from, so it can't be used on a later one by accident. */
@Serializable
data class NodeId(
    val screen: Long,
    val index: Int,
)

@Serializable
enum class Role { BUTTON, TEXT, FIELD, SWITCH, CHECKBOX, IMAGE, LIST, OTHER }

/**
 * One element of the pruned accessibility tree.
 *
 * [secret] marks password, PIN, card and one-time-code fields. The screen reader never copies
 * the contents of such a field into [text].
 */
@Serializable
data class UiNode(
    val id: NodeId,
    val role: Role,
    val window: Int,
    val bounds: Bounds,
    val text: String = "",
    val description: String = "",
    val hint: String = "",
    val resourceName: String = "",
    /** Text found inside a clickable container, such as the title of a list row. */
    val childText: String = "",
    /** Resource names found inside a clickable container, for buttons that only wrap an icon. */
    val childResourceNames: List<String> = emptyList(),
    val parent: Int? = null,
    val clickable: Boolean = false,
    val longClickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val selected: Boolean = false,
    val focused: Boolean = false,
    val enabled: Boolean = true,
    val secret: Boolean = false,
    /** True when the app told the keyboard to show Search as this field's Enter key. */
    val searchKey: Boolean = false,
) {
    /**
     * Everything that tells a person what this element is. A field's own contents are left out:
     * they are what the user typed, not a name.
     */
    val labels: List<String>
        get() = listOf(if (editable) "" else text, description, hint, childText).filter { it.isNotBlank() }

    val label: String get() = labels.firstOrNull().orEmpty()
}

@Serializable
data class ScreenWindow(
    val packageName: String,
    val bounds: Bounds,
)

/**
 * What the phone shows at one moment. Windows and their nodes are listed from the top layer down.
 *
 * [tapArea] excludes the status bar, navigation bar and keyboard. [swipeArea] also excludes the
 * edges where a swipe would trigger a system gesture.
 */
@Serializable
data class ScreenSnapshot(
    val id: Long,
    val packageName: String,
    val windows: List<ScreenWindow>,
    val nodes: List<UiNode>,
    val tapArea: Bounds,
    val swipeArea: Bounds,
    val truncated: Boolean = false,
) {
    fun node(id: NodeId): UiNode? = if (id.screen == this.id) nodes.getOrNull(id.index) else null

    /** The element a tap on [node] really presses: the node itself or its closest clickable container. */
    fun clickTarget(node: UiNode): UiNode? = enclosing(node) { it.clickable }

    fun longClickTarget(node: UiNode): UiNode? = enclosing(node) { it.longClickable }

    private inline fun enclosing(
        node: UiNode,
        accepts: (UiNode) -> Boolean,
    ): UiNode? {
        var current: UiNode? = node
        while (current != null) {
            if (accepts(current)) return current
            current = current.parent?.let(nodes::getOrNull)
        }
        return null
    }

    /** The top window under [point], or null when no readable window is there. */
    fun windowAt(point: Point): Int? = windows.indexOfFirst { point in it.bounds }.takeIf { it >= 0 }

    /** Every node of the top window that covers [point], smallest first. */
    fun nodesAt(point: Point): List<UiNode> {
        val window = windowAt(point) ?: return emptyList()
        return nodes.filter { it.window == window && point in it.bounds }.sortedBy { it.bounds.area }
    }

    /** What can be pressed on this screen and where. Two screens with equal layouts accept the same taps. */
    val layout: Set<LayoutEntry> by lazy {
        nodes
            .filter { it.clickable || it.editable || it.longClickable }
            .mapTo(LinkedHashSet()) { LayoutEntry(windows[it.window].packageName, it.role, it.label, it.bounds) }
    }
}

data class LayoutEntry(
    val packageName: String,
    val role: Role,
    val label: String,
    val bounds: Bounds,
)

/** The result of looking at the screen. A blocked app yields its name and nothing else. */
sealed interface Reading {
    data class Screen(
        val snapshot: ScreenSnapshot,
    ) : Reading

    data class Blocked(
        val packageName: String,
        val appName: String,
    ) : Reading

    data class Unavailable(
        val reason: String,
    ) : Reading
}
