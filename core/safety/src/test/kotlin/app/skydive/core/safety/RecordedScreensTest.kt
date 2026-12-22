package app.skydive.core.safety

import app.skydive.core.model.Bounds
import app.skydive.core.model.NodeId
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScreenWindow
import app.skydive.core.model.UiNode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Replays screens recorded on a real phone, saved in src/test/resources/screens. Each file lists the elements
 * that must be asked about ("asks") and those that must not ("free").
 */
class RecordedScreensTest {
    private suspend fun tap(
        screen: ScreenSnapshot,
        index: Int,
    ): StepResult {
        val driver =
            object : PhoneDriver {
                override suspend fun read() = Reading.Screen(screen)

                override suspend fun perform(approval: Approval): String? = null

                override suspend fun settle() = Unit
            }
        val phone = GatedPhone(driver, SafetyGate(BlockedApps(), { it }, { "en" }, { 0L }))
        return phone.perform(PhoneAction.Tap(screen.nodes[index].id), screen).steps.single()
    }

    @Test
    fun `the rules hold on every recorded screen`() =
        runTest {
            val folder = File(checkNotNull(javaClass.getResource("/screens")).toURI())
            for (file in folder.listFiles().orEmpty().filter { it.extension == "json" }) {
                val recording = ScreenRecording.decode(file.readText())
                for (index in recording.asks) {
                    assertTrue("${file.name} $index", tap(recording.screen, index) is StepResult.NeedsConfirmation)
                }
                for (index in recording.free) {
                    assertEquals("${file.name} $index", StepResult.Done, tap(recording.screen, index))
                }
            }
        }

    @Test
    fun `a recording keeps what the rules need and drops what is personal`() {
        val full = Bounds(0, 0, 1000, 2000)

        fun node(
            text: String,
            clickable: Boolean,
        ) = UiNode(NodeId(1, 0), Role.TEXT, 0, full, text = text, clickable = clickable)
        val screen =
            ScreenSnapshot(
                1,
                "com.example.shop",
                listOf(ScreenWindow("com.example.shop", full)),
                listOf(
                    node("Meet me at my house tonight", false),
                    node("Send", true),
                    node("Card ending 4411", true),
                    node("You will pay the total to Sam", false),
                ),
                full,
                full,
            )
        val kept = ScreenRecording.decode(ScreenRecording.of(screen).encode()).screen
        assertEquals(listOf("…", "Send", "…", "pay"), kept.nodes.map { it.text })
    }
}
