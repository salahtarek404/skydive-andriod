package app.skydive.device.accessibility

import app.skydive.core.model.Bounds
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TreePrunerTest {
    private data class Fake(
        override val className: String = "android.view.View",
        override val text: String = "",
        override val description: String = "",
        override val hint: String = "",
        override val labelledBy: String = "",
        override val resourceName: String = "",
        override val bounds: Bounds = Bounds(0, 0, 100, 100),
        override val visible: Boolean = true,
        override val password: Boolean = false,
        override val showingHint: Boolean = false,
        override val clickable: Boolean = false,
        override val longClickable: Boolean = false,
        override val editable: Boolean = false,
        override val scrollable: Boolean = false,
        override val checkable: Boolean = false,
        override val checked: Boolean = false,
        override val selected: Boolean = false,
        override val focused: Boolean = false,
        override val enabled: Boolean = true,
        val inside: List<Fake> = emptyList(),
    ) : RawNode {
        override val children get() = inside.asSequence()
    }

    private val area = Bounds(0, 0, 1000, 2000)

    private fun prune(
        vararg nodes: Fake,
        max: Int = 220,
        searchKeyIn: String? = null,
    ) = TreePruner(max).prune(
        5,
        "com.example",
        listOf(RawWindow("com.example", area, Fake(bounds = area, inside = nodes.toList()))),
        area,
        area,
        searchKeyIn,
    )

    @Test
    fun `keeps labelled and interactive elements only`() {
        val screen =
            prune(
                Fake(),
                Fake(text = "Title"),
                Fake(clickable = true),
                Fake(text = "Gone", visible = false),
            ).snapshot
        assertEquals(listOf("Title", ""), screen.nodes.map { it.text })
        assertEquals(listOf(0, 1), screen.nodes.map { it.id.index })
        assertTrue(screen.nodes.all { it.id.screen == 5L })
    }

    @Test
    fun `only the focused field of the app that asked for it has a search key`() {
        val nodes =
            arrayOf(
                Fake(editable = true, focused = true),
                Fake(editable = true),
                Fake(clickable = true, focused = true),
            )
        val keys = { app: String? -> prune(*nodes, searchKeyIn = app).snapshot.nodes.map { it.searchKey } }
        assertEquals(listOf(true, false, false), keys("com.example"))
        assertEquals(listOf(false, false, false), keys("com.other"))
        assertEquals(listOf(false, false, false), keys(null))
    }

    @Test
    fun `what the app's own pop-up covers is left out`() {
        val popUp = Bounds(0, 0, 1000, 500)
        val screen =
            TreePruner()
                .prune(
                    1,
                    "com.example",
                    listOf(
                        RawWindow("com.example", popUp, Fake(bounds = popUp, inside = listOf(Fake(text = "Close")))),
                        RawWindow(
                            "com.example",
                            area,
                            Fake(
                                bounds = area,
                                inside =
                                    listOf(
                                        Fake(text = "Under it"),
                                        Fake(text = "Below it", bounds = Bounds(0, 600, 100, 700)),
                                    ),
                            ),
                        ),
                    ),
                    area,
                    area,
                ).snapshot
        assertEquals(listOf("Close", "Below it"), screen.nodes.map { it.text })
    }

    @Test
    fun `password contents can't be read by any route`() {
        val fields =
            listOf(
                Fake(text = "hunter2", password = true, editable = true),
                Fake(text = "hunter2", password = true),
                Fake(text = "hunter2", editable = true, hint = "PIN"),
                Fake(text = "hunter2", editable = true, resourceName = "app:id/password_input"),
                Fake(text = "hunter2", editable = true, labelledBy = "Card number"),
                Fake(text = "hunter2", editable = true, description = "One-time code"),
                Fake(password = true, inside = listOf(Fake(text = "hunter2"))),
            )
        for (field in fields) {
            for (root in listOf(field, Fake(clickable = true, inside = listOf(field)))) {
                val screen = prune(root).snapshot
                assertFalse("$field", screen.toString().contains("hunter2"))
                assertFalse("$field", ScreenText.render(screen).contains("hunter2"))
            }
            val pruned = prune(field.copy(clickable = true)).snapshot
            assertTrue("$field", pruned.nodes.single().secret)
        }
    }

    @Test
    fun `a placeholder is a hint, not typed text`() {
        val node = prune(Fake(text = "Search", showingHint = true, editable = true)).snapshot.nodes.single()
        assertEquals("", node.text)
        assertEquals("Search", node.hint)
        assertEquals("Search", node.label)
        assertEquals(Role.FIELD, node.role)
    }

    @Test
    fun `a button carries the names of what is inside it, once`() {
        val row =
            Fake(
                clickable = true,
                inside =
                    listOf(
                        Fake(text = "Wi-Fi"),
                        Fake(text = "Connected"),
                        Fake(resourceName = "app:id/ic_signal"),
                        Fake(text = "Forget", clickable = true),
                    ),
            )
        val screen = prune(row).snapshot
        assertEquals(listOf("Wi-Fi Connected", "Forget"), screen.nodes.map { it.label })
        assertEquals(listOf("ic_signal"), screen.nodes[0].childResourceNames)
        assertEquals(0, screen.nodes[1].parent)
    }

    @Test
    fun `clips to the window and drops what is outside`() {
        val screen =
            prune(
                Fake(text = "Half", bounds = Bounds(900, 0, 1100, 100)),
                Fake(text = "Off", bounds = Bounds(1000, 0, 1100, 100)),
            ).snapshot
        assertEquals(Bounds(900, 0, 1000, 100), screen.nodes.single().bounds)
    }

    @Test
    fun `stops at the limit and says so`() {
        val screen = prune(*Array(10) { Fake(text = "Row $it") }, max = 4).snapshot
        assertEquals(4, screen.nodes.size)
        assertTrue(screen.truncated)
        assertFalse(prune(Fake(text = "One")).snapshot.truncated)
    }

    @Test
    fun `sources line up with the elements`() {
        val pruned = prune(Fake(), Fake(text = "A"), Fake(text = "B"))
        assertEquals(pruned.snapshot.nodes.map { it.text }, pruned.sources.map { it.text })
    }
}
