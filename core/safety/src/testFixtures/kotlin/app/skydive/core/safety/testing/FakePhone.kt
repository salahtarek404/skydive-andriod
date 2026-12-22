package app.skydive.core.safety.testing

import app.skydive.core.model.Bounds
import app.skydive.core.model.GlobalKey
import app.skydive.core.model.NodeId
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.model.Role
import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.ScreenWindow
import app.skydive.core.model.UiNode
import app.skydive.core.safety.Approval
import app.skydive.core.safety.BlockedApps
import app.skydive.core.safety.GatedPhone
import app.skydive.core.safety.PhoneDriver
import app.skydive.core.safety.Picture
import app.skydive.core.safety.SafetyGate

const val HOME = "com.example.launcher"
const val APP = "com.example.notes"
private val full = Bounds(0, 0, 1000, 2000)

/** A pretend phone behind the real safety gate. [react] says what each app does when touched. */
class FakePhone(
    var front: String = HOME,
    var nodes: List<UiNode> = listOf(button("Apps")),
    private val react: FakePhone.(PhoneAction, UiNode?) -> Unit = { _, _ -> },
) : PhoneDriver {
    val done = mutableListOf<PhoneAction>()

    /** What the next actions report instead of working. Null lets one through. */
    val problems = ArrayDeque<String?>()
    private var reads = 0L

    /** Lets a test change the screen just before a given read. */
    var beforeRead: (Long) -> Unit = {}
    private var now = 0L

    val gated = GatedPhone(this, SafetyGate(BlockedApps(), { it }, { "en" }, ::tick))

    override suspend fun read(): Reading {
        val id = ++reads
        beforeRead(id)
        return Reading.Screen(
            ScreenSnapshot(
                id = id,
                packageName = front,
                windows = listOf(ScreenWindow(front, full)),
                nodes =
                    nodes.mapIndexed { index, node ->
                        val top = 150 + index * 100
                        node.copy(id = NodeId(id, index), bounds = Bounds(100, top, 900, top + 90))
                    },
                tapArea = Bounds(0, 100, 1000, 1900),
                swipeArea = Bounds(60, 100, 940, 1860),
            ),
        )
    }

    override suspend fun perform(approval: Approval): String? {
        val action = approval.action
        problems.removeFirstOrNull()?.let { return it }
        done += action
        val target = approval.target
        if (action == PhoneAction.Global(GlobalKey.HOME)) show(HOME, button("Apps")) else react(action, target)
        return null
    }

    override suspend fun capture() = Picture(ByteArray(1), full.width, full.height)

    override suspend fun settle() = Unit

    private fun tick(): Long {
        now += STEP_MS
        return now
    }

    fun show(
        packageName: String,
        vararg shown: UiNode,
    ) {
        front = packageName
        nodes = shown.toList()
    }

    private companion object {
        // Slow enough that the gate's limit on actions per minute never applies here.
        const val STEP_MS = 2_000L
    }
}

private fun node(role: Role) = UiNode(id = NodeId(0, 0), role = role, window = 0, bounds = full, clickable = true)

fun button(text: String) = node(Role.BUTTON).copy(text = text)

fun field(
    hint: String,
    text: String = "",
    focused: Boolean = false,
    secret: Boolean = false,
) = node(Role.FIELD).copy(hint = hint, text = text, focused = focused, secret = secret, editable = true)
