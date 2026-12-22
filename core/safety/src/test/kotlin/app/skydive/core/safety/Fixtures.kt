package app.skydive.core.safety

import app.skydive.core.model.Bounds
import app.skydive.core.model.NodeId
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScreenWindow
import app.skydive.core.model.UiNode

internal val FULL = Bounds(0, 0, 1000, 2000)
internal val TAP_AREA = Bounds(0, 100, 1000, 1900)
internal val SWIPE_AREA = Bounds(60, 100, 940, 1860)

/** Builds a screen with one element per 100-pixel row. */
internal class ScreenBuilder(
    private val id: Long,
    private val packageName: String,
) {
    private val nodes = mutableListOf<UiNode>()

    fun add(node: UiNode): UiNode {
        val index = nodes.size
        val bounds = if (node.bounds == FULL) row(index) else node.bounds
        return node.copy(id = NodeId(id, index), bounds = bounds).also(nodes::add)
    }

    fun button(
        text: String = "",
        description: String = "",
        resource: String = "",
        childText: String = "",
        bounds: Bounds = FULL,
        enabled: Boolean = true,
        longClickable: Boolean = false,
    ) = add(
        blank(Role.BUTTON).copy(
            text = text,
            description = description,
            resourceName = resource,
            childText = childText,
            bounds = bounds,
            clickable = true,
            longClickable = longClickable,
            enabled = enabled,
        ),
    )

    fun text(
        text: String,
        parent: UiNode? = null,
        bounds: Bounds = FULL,
    ) = add(blank(Role.TEXT).copy(text = text, parent = parent?.id?.index, bounds = bounds))

    fun field(
        hint: String,
        resource: String = "",
        secret: Boolean = false,
        text: String = "",
    ) = add(
        blank(Role.FIELD).copy(
            hint = hint,
            text = text,
            resourceName = resource,
            editable = true,
            clickable = true,
            secret = secret,
        ),
    )

    fun blankIcon() = blank(Role.BUTTON).copy(clickable = true)

    fun build() =
        ScreenSnapshot(id, packageName, listOf(ScreenWindow(packageName, FULL)), nodes.toList(), TAP_AREA, SWIPE_AREA)

    private fun blank(role: Role) = UiNode(id = NodeId(id, 0), role = role, window = 0, bounds = FULL)

    private fun row(index: Int) = Bounds(100, 150 + index * 100, 900, 240 + index * 100)
}

internal fun screen(
    id: Long = 1,
    packageName: String = "com.example.app",
    build: ScreenBuilder.() -> Unit,
): ScreenSnapshot = ScreenBuilder(id, packageName).apply(build).build()

internal fun ScreenSnapshot.reading() = Reading.Screen(this)

internal fun ScreenSnapshot.labelled(name: String): UiNode =
    nodes.first {
        name in it.labels || it.resourceName == name
    }

internal fun ScreenSnapshot.tap(name: String) = PhoneAction.Tap(labelled(name).id)

internal class TestClock(
    var now: Long = 100_000,
) : () -> Long {
    override fun invoke() = now
}

internal fun gate(
    clock: TestClock = TestClock(),
    language: String = "en",
    names: Map<String, String> = emptyMap(),
    actionsPerMinute: Int = 40,
) = SafetyGate(BlockedApps(), { names[it] ?: it }, { language }, clock, actionsPerMinute)
