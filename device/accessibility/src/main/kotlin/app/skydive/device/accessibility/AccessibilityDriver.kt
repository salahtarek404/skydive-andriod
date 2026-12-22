/*
 * Taps, typing and gestures adapted from AgentService.kt in Diva
 * (Copyright (c) 2026 Vaardan Chennupati, MIT, see licenses/Diva-MIT.txt).
 * Changed: acts only on an approval from the safety gate, presses exactly the approved
 * element, and never falls back to a sideways swipe or an unchecked spot.
 */
package app.skydive.device.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import app.skydive.core.commands.FreshScreen
import app.skydive.core.commands.GestureRules
import app.skydive.core.model.GlobalKey
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Point
import app.skydive.core.model.Reading
import app.skydive.core.model.ScrollDirection
import app.skydive.core.model.UiNode
import app.skydive.core.safety.Approval
import app.skydive.core.safety.PhoneDriver
import app.skydive.core.safety.Picture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

internal class AccessibilityDriver(
    private val service: AccessibilityService,
    private val reader: ScreenReader,
    private val fresh: FreshScreen,
    /** True while the user is being asked. Nothing may be touched then, least of all the answer. */
    private val asking: () -> Boolean,
) : PhoneDriver {
    private var current: PrunedScreen? = null

    override suspend fun read(): Reading =
        withContext(Dispatchers.Default) {
            val result = reader.read()
            current = result.pruned
            result.reading
        }

    override suspend fun perform(approval: Approval): String? =
        withContext(Dispatchers.Default) {
            val screen = current
            when {
                !approval.consume() -> "That approval was already used."
                asking() -> "Skydive is waiting for the user's answer."
                screen == null || screen.snapshot.id != approval.screen.id -> PhoneDriver.STALE
                else -> {
                    fresh.acted(SystemClock.uptimeMillis())
                    act(approval, screen)
                }
            }
        }

    override suspend fun capture(): Picture? = ScreenPhoto.take(service)

    override suspend fun settle() {
        while (!fresh.settled(SystemClock.uptimeMillis())) delay(POLL_MS)
        fresh.published(SystemClock.uptimeMillis())
    }

    private suspend fun act(
        approval: Approval,
        screen: PrunedScreen,
    ): String? {
        val target = approval.target
        return when (val action = approval.action) {
            is PhoneAction.OnNode -> {
                val node = checkNotNull(target)
                val info = live(node, screen) ?: return PhoneDriver.STALE
                when (action) {
                    is PhoneAction.Tap ->
                        press(
                            node,
                            info,
                            screen,
                            node.clickable,
                            AccessibilityNodeInfo.ACTION_CLICK,
                            TAP_MS,
                        )
                    is PhoneAction.LongPress ->
                        press(node, info, screen, node.longClickable, AccessibilityNodeInfo.ACTION_LONG_CLICK, HOLD_MS)
                    is PhoneAction.TypeText -> type(info, action.text)
                    is PhoneAction.Submit -> submit(info)
                }
            }
            is PhoneAction.Scroll -> scroll(action.direction, target, screen)
            is PhoneAction.TapPoint -> result(gesture(listOf(action.point), TAP_MS), "The tap was interrupted.")
            is PhoneAction.Swipe ->
                result(gesture(listOf(action.from, action.to), action.durationMs), "The swipe was interrupted.")
            is PhoneAction.Global ->
                result(
                    service.performGlobalAction(global(action.key)),
                    "Android refused that key.",
                )
            is PhoneAction.OpenApp -> openApp(action.packageName)
            is PhoneAction.OpenLink -> start(PhoneIntents.link(action))
            is PhoneAction.OpenChat -> start(PhoneIntents.chat(action.contact))
            is PhoneAction.OpenSettings -> start(PhoneIntents.settings(action.page))
            is PhoneAction.SetTimer ->
                startThenShow(PhoneIntents.timer(action.seconds), PhoneIntents.timers())
            is PhoneAction.SetAlarm ->
                startThenShow(PhoneIntents.alarm(action.hour, action.minute), PhoneIntents.alarms())
        }
    }

    private fun result(
        ok: Boolean,
        failure: String,
    ): String? = if (ok) null else failure

    /** The live node behind [node], or null if it no longer matches what the gate approved. */
    private fun live(
        node: UiNode,
        screen: PrunedScreen,
    ): AccessibilityNodeInfo? {
        val source = screen.sources[node.id.index] as? LiveNode ?: return null
        val same =
            source.info.refresh() &&
                source.visible &&
                source.enabled == node.enabled &&
                source.editable == node.editable &&
                source.description.trim() == node.description &&
                (node.editable || source.text.trim() == node.text) &&
                TreePruner.isSecret(source) == node.secret
        return if (same) source.info else null
    }

    private suspend fun press(
        node: UiNode,
        info: AccessibilityNodeInfo,
        screen: PrunedScreen,
        supported: Boolean,
        action: Int,
        durationMs: Long,
    ): String? {
        if (supported && info.performAction(action)) return null
        // Some apps ignore the action and only react to a finger. Touch it only if nothing covers it.
        val center = node.bounds.center
        val top = screen.snapshot.nodesAt(center).firstOrNull { it.clickable || it.longClickable || it.editable }
        if (supported && top?.id != node.id) return "Something covers that element."
        return result(gesture(listOf(center), durationMs), "The tap was interrupted.")
    }

    private suspend fun type(
        info: AccessibilityNodeInfo,
        text: String,
    ): String? {
        if (!info.isFocused) info.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val before = info.text?.toString().orEmpty()
        val arguments = Bundle()
        arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        val set = info.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        if (!set && !paste(info, text)) return "The field refused the text."
        repeat(TYPE_CHECKS) {
            delay(POLL_MS)
            if (!info.refresh()) return null // The app replaced the field, for example with results.
            val shown = if (info.isShowingHintText) "" else info.text?.toString().orEmpty()
            if (shown == text ||
                (text.isEmpty() && ClearedField.isPlaceholder(before, shown, info.hintText))
            ) {
                return null
            }
        }
        return if (text.isEmpty()) "The field didn't clear." else "The field doesn't show the text."
    }

    /**
     * For fields that won't take text directly. It goes through the clipboard, which is emptied afterwards so
     * that the words don't stay there. The gate has already refused private fields.
     */
    private suspend fun paste(
        info: AccessibilityNodeInfo,
        text: String,
    ): Boolean {
        if (text.isEmpty()) return false
        val clipboard = service.getSystemService(ClipboardManager::class.java)
        val all = Bundle()
        all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
        all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, info.text?.length ?: 0)
        info.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, all)
        clipboard.setPrimaryClip(ClipData.newPlainText("", text))
        val pasted = info.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        delay(POLL_MS)
        clipboard.clearPrimaryClip()
        return pasted
    }

    private fun submit(info: AccessibilityNodeInfo): String? {
        if (!info.isFocused) info.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return result(info.performAction(AccessibilityAction.ACTION_IME_ENTER.id), "The field has no Enter key.")
    }

    private suspend fun scroll(
        direction: ScrollDirection,
        target: UiNode?,
        screen: PrunedScreen,
    ): String? {
        val wanted = scrollActions(direction)
        val candidates =
            if (target !=
                null
            ) {
                listOf(target)
            } else {
                screen.snapshot.nodes
                    .filter { it.scrollable }
                    .sortedByDescending { it.bounds.area }
            }
        for (node in candidates) {
            val info = live(node, screen) ?: continue
            if (target == null && movesAcross(direction, info)) continue
            val action = info.actionList.firstOrNull { it.id in wanted } ?: continue
            return result(info.performAction(action.id), "There is nothing more to scroll.")
        }
        // A sideways swipe could delete or archive an item, so only up and down fall back to a finger.
        val vertical = direction == ScrollDirection.UP || direction == ScrollDirection.DOWN
        if (!vertical || target != null) return "That can't be scrolled this way."
        val swipe = GestureRules.scroll(direction, screen.snapshot.swipeArea)
        return result(gesture(listOf(swipe.from, swipe.to), swipe.durationMs), "The scroll was interrupted.")
    }

    private fun movesAcross(
        direction: ScrollDirection,
        info: AccessibilityNodeInfo,
    ): Boolean {
        if (direction != ScrollDirection.UP && direction != ScrollDirection.DOWN) return false
        return sidewaysOnly(
            info.className?.toString().orEmpty(),
            info.actionList.map { it.id }.toSet(),
            scrollActions(ScrollDirection.LEFT) + scrollActions(ScrollDirection.RIGHT),
            setOf(AccessibilityAction.ACTION_SCROLL_UP.id, AccessibilityAction.ACTION_SCROLL_DOWN.id),
        )
    }

    private fun scrollActions(direction: ScrollDirection): Set<Int> =
        when (direction) {
            ScrollDirection.UP ->
                setOf(
                    AccessibilityAction.ACTION_SCROLL_UP.id,
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                )
            ScrollDirection.DOWN ->
                setOf(
                    AccessibilityAction.ACTION_SCROLL_DOWN.id,
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
                )
            ScrollDirection.LEFT -> setOf(AccessibilityAction.ACTION_SCROLL_LEFT.id)
            ScrollDirection.RIGHT -> setOf(AccessibilityAction.ACTION_SCROLL_RIGHT.id)
        }

    private fun global(key: GlobalKey): Int =
        when (key) {
            GlobalKey.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            GlobalKey.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            GlobalKey.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            GlobalKey.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            GlobalKey.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        }

    private fun openApp(packageName: String): String? {
        val intent = service.packageManager.getLaunchIntentForPackage(packageName) ?: return "That app isn't installed."
        intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return start(intent)
    }

    private fun start(intent: Intent): String? =
        try {
            service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            null
        } catch (_: ActivityNotFoundException) {
            "No app can open that."
        } catch (_: SecurityException) {
            "Android didn't allow opening that."
        }

    /** The clock can work without showing anything, so its list is opened too. That part may fail. */
    private suspend fun startThenShow(
        work: Intent,
        list: Intent,
    ): String? {
        start(work)?.let { return it }
        delay(CLOCK_MS)
        start(list)
        return null
    }

    private suspend fun gesture(
        points: List<Point>,
        durationMs: Long,
    ): Boolean {
        val path = Path()
        path.moveTo(points.first().x.toFloat(), points.first().y.toFloat())
        points.drop(1).forEach { path.lineTo(it.x.toFloat(), it.y.toFloat()) }
        val gesture =
            GestureDescription
                .Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
                .build()
        return suspendCancellableCoroutine { waiting ->
            val callback =
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gesture: GestureDescription?) = finish(true)

                    override fun onCancelled(gesture: GestureDescription?) = finish(false)

                    private fun finish(ok: Boolean) {
                        if (waiting.isActive) waiting.resume(ok)
                    }
                }
            if (!service.dispatchGesture(gesture, callback, null) && waiting.isActive) waiting.resume(false)
        }
    }

    private companion object {
        const val TAP_MS = 60L
        const val HOLD_MS = 700L
        const val POLL_MS = 50L
        const val CLOCK_MS = 800L
        const val TYPE_CHECKS = 30
    }
}
