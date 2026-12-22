/*
 * Adapted from ScreenReader.kt in Diva
 * (Copyright (c) 2026 Vaardan Chennupati, MIT, see licenses/Diva-MIT.txt).
 * Changed: private fields are never copied, ids are tied to one screen, protected apps stop
 * the read before any content is touched, and buttons carry the names of what is inside them.
 */
package app.skydive.device.accessibility

import app.skydive.core.model.Bounds
import app.skydive.core.model.NodeId
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScreenWindow
import app.skydive.core.model.UiNode
import app.skydive.core.safety.PrivateFields

/** The parts of an accessibility node the pruner needs. Tests supply their own. */
interface RawNode {
    val className: String
    val text: String
    val description: String
    val hint: String

    /** The text of the label that names this field, if the app declares one. */
    val labelledBy: String
    val resourceName: String
    val bounds: Bounds
    val visible: Boolean
    val password: Boolean

    /** True when [text] is only the placeholder of an empty field. */
    val showingHint: Boolean
    val clickable: Boolean
    val longClickable: Boolean
    val editable: Boolean
    val scrollable: Boolean
    val checkable: Boolean
    val checked: Boolean
    val selected: Boolean
    val focused: Boolean
    val enabled: Boolean
    val children: Sequence<RawNode>
}

class RawWindow(
    val packageName: String,
    val bounds: Bounds,
    val root: RawNode,
)

/** [sources] holds the live node behind each element, by index. */
class PrunedScreen(
    val snapshot: ScreenSnapshot,
    val sources: List<RawNode>,
)

/** Turns accessibility trees into the short list of elements that matter. */
class TreePruner(
    private val maxNodes: Int = 220,
) {
    fun prune(
        id: Long,
        packageName: String,
        windows: List<RawWindow>,
        tapArea: Bounds,
        swipeArea: Bounds,
        /** The app whose focused field has a Search key on the keyboard, if any. */
        searchKeyIn: String? = null,
    ): PrunedScreen {
        val pass = Pass(id, windows.map { it.packageName == searchKeyIn })
        windows.forEachIndexed { index, window ->
            // Windows come from the top down. What an app's own pop-up covers can't be seen or tapped.
            pass.covers = windows.take(index).filter { it.packageName == window.packageName }.map { it.bounds }
            pass.walk(window.root, index, window.bounds, null, false, 0)
        }
        val snapshot =
            ScreenSnapshot(
                id = id,
                packageName = packageName,
                windows = windows.map { ScreenWindow(it.packageName, it.bounds) },
                nodes = pass.nodes,
                tapArea = tapArea,
                swipeArea = swipeArea,
                truncated = pass.truncated,
            )
        return PrunedScreen(snapshot, pass.sources)
    }

    private inner class Pass(
        private val id: Long,
        private val searchKeys: List<Boolean>,
    ) {
        val nodes = mutableListOf<UiNode>()
        val sources = mutableListOf<RawNode>()
        var truncated = false
        var covers = emptyList<Bounds>()
        private var visited = 0

        /** [named] is true inside a button that already lists its contents. */
        fun walk(
            raw: RawNode,
            window: Int,
            windowBounds: Bounds,
            parent: Int?,
            named: Boolean,
            depth: Int,
        ) {
            if (nodes.size >= maxNodes || visited++ > MAX_VISITED || depth > MAX_DEPTH) {
                truncated = true
                return
            }
            if (!raw.visible) return
            val bounds = raw.bounds.intersect(windowBounds)
            val hidden = bounds.isEmpty || covers.any { it.intersect(bounds) == bounds }
            val node = if (hidden) null else describe(raw, window, bounds, parent)
            val keep = node != null && (node.interactive() || (!named && node.label.isNotEmpty()))
            if (keep) {
                nodes += checkNotNull(node)
                sources += raw
            }
            // Nothing inside a private field is looked at.
            if (node?.secret == true) return
            val next = if (keep) nodes.lastIndex else parent
            val inside = named || (keep && node?.childText?.isNotEmpty() == true)
            raw.children.forEach { walk(it, window, windowBounds, next, inside, depth + 1) }
        }

        private fun UiNode.interactive() = clickable || longClickable || editable || scrollable || checkable

        private fun describe(
            raw: RawNode,
            window: Int,
            bounds: Bounds,
            parent: Int?,
        ): UiNode {
            val secret = isSecret(raw)
            val placeholder = if (!secret && raw.showingHint) raw.text.trim() else ""
            val inner =
                if (!secret &&
                    (raw.clickable || raw.longClickable)
                ) {
                    Contents().apply { collect(raw, 0) }
                } else {
                    null
                }
            return UiNode(
                id = NodeId(id, nodes.size),
                role = role(raw),
                window = window,
                bounds = bounds,
                text = if (secret || raw.showingHint) "" else raw.text.trim(),
                description = raw.description.trim(),
                hint = listOf(raw.hint, placeholder, raw.labelledBy).firstOrNull { it.isNotBlank() }.orEmpty().trim(),
                resourceName = raw.resourceName.substringAfterLast('/'),
                childText = inner?.text.orEmpty(),
                childResourceNames = inner?.resourceNames.orEmpty(),
                parent = parent,
                clickable = raw.clickable,
                longClickable = raw.longClickable,
                editable = raw.editable,
                scrollable = raw.scrollable,
                checkable = raw.checkable,
                checked = raw.checked,
                selected = raw.selected,
                focused = raw.focused,
                enabled = raw.enabled,
                secret = secret,
                searchKey = raw.editable && raw.focused && searchKeys[window],
            )
        }
    }

    /** What a button shows when the words and icons are separate elements inside it. */
    private class Contents {
        private val words = mutableListOf<String>()
        val resourceNames = mutableListOf<String>()
        val text: String get() = words.distinct().joinToString(" ").take(MAX_CHILD_TEXT)

        fun collect(
            raw: RawNode,
            depth: Int,
        ) {
            if (depth > MAX_CHILD_DEPTH || resourceNames.size > MAX_CHILDREN) return
            raw.children.filter { it.visible && !isSecret(it) }.forEach { child ->
                // A button inside a button speaks for itself.
                if (child.clickable) return@forEach
                if (!child.editable) {
                    words +=
                        listOf(child.text, child.description).map(String::trim).filter(String::isNotEmpty)
                }
                if (child.resourceName.isNotEmpty()) resourceNames += child.resourceName.substringAfterLast('/')
                collect(child, depth + 1)
            }
        }
    }

    companion object {
        private const val MAX_VISITED = 4000
        private const val MAX_DEPTH = 60
        private const val MAX_CHILD_DEPTH = 6
        private const val MAX_CHILDREN = 40
        private const val MAX_CHILD_TEXT = 400

        fun isSecret(raw: RawNode): Boolean {
            if (raw.password) return true
            if (!raw.editable) return false
            val names = listOf(raw.description, raw.hint, raw.labelledBy, if (raw.showingHint) raw.text else "")
            return PrivateFields.matches(false, names, raw.resourceName)
        }

        private fun role(raw: RawNode): Role {
            val name = raw.className.substringAfterLast('.')
            return when {
                raw.editable -> Role.FIELD
                "Switch" in name || "ToggleButton" in name -> Role.SWITCH
                "CheckBox" in name || "RadioButton" in name || raw.checkable -> Role.CHECKBOX
                "Button" in name -> Role.BUTTON
                raw.scrollable -> Role.LIST
                raw.clickable -> Role.BUTTON
                "Image" in name -> Role.IMAGE
                raw.text.isNotBlank() -> Role.TEXT
                else -> Role.OTHER
            }
        }
    }
}
