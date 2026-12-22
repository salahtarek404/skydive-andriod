package app.skydive.core.safety

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode
import kotlin.math.abs

/** Finds an element from an earlier screen on the current one. */
internal object TargetMatcher {
    private const val MAX_SHIFT = 0.04

    /** Null unless exactly one element has the same identity and is still in nearly the same place. */
    fun find(
        node: UiNode,
        seen: ScreenSnapshot,
        now: ScreenSnapshot,
    ): UiNode? {
        if (seen.id == now.id) return node
        return now.nodes
            .filter { sameIdentity(node, seen, it, now) && nearby(node, it, now) }
            .let { it.singleOrNull() ?: it.singleOrNull { match -> match.bounds == node.bounds } }
    }

    private fun sameIdentity(
        a: UiNode,
        aScreen: ScreenSnapshot,
        b: UiNode,
        bScreen: ScreenSnapshot,
    ) = a.role == b.role &&
        a.resourceName == b.resourceName &&
        a.labels == b.labels &&
        a.secret == b.secret &&
        a.editable == b.editable &&
        aScreen.windows[a.window].packageName == bScreen.windows[b.window].packageName

    private fun nearby(
        a: UiNode,
        b: UiNode,
        screen: ScreenSnapshot,
    ): Boolean {
        val area = screen.windows[b.window].bounds
        return abs(a.bounds.center.x - b.bounds.center.x) <= area.width * MAX_SHIFT &&
            abs(a.bounds.center.y - b.bounds.center.y) <= area.height * MAX_SHIFT
    }
}
