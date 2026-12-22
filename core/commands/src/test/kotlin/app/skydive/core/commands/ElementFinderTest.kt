package app.skydive.core.commands

import app.skydive.core.commands.ElementFinder.Match
import app.skydive.core.model.Bounds
import app.skydive.core.model.NodeId
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScreenWindow
import app.skydive.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Test

class ElementFinderTest {
    private val area = Bounds(0, 0, 1000, 2000)

    private fun screen(vararg nodes: UiNode) =
        ScreenSnapshot(
            1,
            "a",
            listOf(ScreenWindow("a", area)),
            nodes.mapIndexed { i, node -> node.copy(id = NodeId(1, i)) },
            area,
            area,
        )

    private fun button(text: String) = UiNode(NodeId(1, 0), Role.BUTTON, 0, area, text = text, clickable = true)

    private fun field(focused: Boolean = false) =
        UiNode(NodeId(1, 0), Role.FIELD, 0, area, hint = "Name", editable = true, focused = focused)

    @Test
    fun `finds exactly one label`() {
        val page = screen(button("General"), button("General settings"))
        assertEquals(Match.One(page.nodes[0]), ElementFinder.byLabel(page, "general"))
        assertEquals(Match.One(page.nodes[1]), ElementFinder.byLabel(page, "settings"))
        assertEquals(Match.None, ElementFinder.byLabel(page, "Music"))
        assertEquals(Match.Several(2), ElementFinder.byLabel(screen(button("General"), button("General")), "General"))
    }

    @Test
    fun `a label inside a button is the same match`() {
        val label = UiNode(NodeId(1, 0), Role.TEXT, 0, area, text = "Alarm", parent = 0)
        val page = screen(button("Alarm"), label)
        assertEquals(Match.One(page.nodes[0]), ElementFinder.byLabel(page, "Alarm"))
    }

    @Test
    fun `prefers the focused field`() {
        val page = screen(field(), field(focused = true))
        assertEquals(Match.One(page.nodes[1]), ElementFinder.textField(page))
        assertEquals(Match.Several(2), ElementFinder.textField(screen(field(), field())))
        assertEquals(Match.None, ElementFinder.textField(screen(button("x"))))
    }
}
