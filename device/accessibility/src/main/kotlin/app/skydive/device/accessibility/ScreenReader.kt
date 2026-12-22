/*
 * Window selection adapted from ScreenReader.kt in Diva
 * (Copyright (c) 2026 Vaardan Chennupati, MIT, see licenses/Diva-MIT.txt).
 */
package app.skydive.device.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import app.skydive.core.model.Bounds
import app.skydive.core.model.Reading

/** Reads what is on the screen. Stops at the name when a protected app is showing. */
internal class ScreenReader(
    private val service: AccessibilityService,
    private val isBlocked: (packageName: String) -> Boolean,
    private val appName: (packageName: String) -> String,
) {
    private val pruner = TreePruner()
    private var lastId = 0L

    class Result(
        val reading: Reading,
        val pruned: PrunedScreen?,
    )

    private class Found(
        val window: AccessibilityWindowInfo,
        val root: AccessibilityNodeInfo,
        val packageName: String,
        val bounds: Bounds,
    )

    fun read(): Result {
        // Android keeps a copy of the screen and trusts apps to report every change. Some don't, and the
        // safety gate has to see what is really there.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.clearCache()
        val all = service.windows.sortedByDescending { it.layer }
        val areas = areas(all)
        val found = mutableListOf<Found>()
        for (window in all) {
            if (window.type in ignoredTypes) continue
            val bounds = window.bounds()
            // Leaves out the status and navigation bars, but keeps an open notification shade.
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION && bounds.intersect(areas.tap).isEmpty) continue
            val root = window.root
            if (root == null) {
                if (window.type ==
                    AccessibilityWindowInfo.TYPE_APPLICATION
                ) {
                    return unavailable("The app is still loading.")
                }
                continue
            }
            val name = root.packageName?.toString().orEmpty()
            if (isBlocked(name)) return Result(Reading.Blocked(name, appName(name)), null)
            if (name == service.packageName) return unavailable("Skydive itself is open.")
            found += Found(window, root, name, bounds)
        }
        val apps = found.filter { it.window.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val main = apps.firstOrNull { it.window.isActive } ?: apps.firstOrNull() ?: found.firstOrNull()
        if (main == null) return unavailable("Nothing on the screen can be read.")
        val windows = found.map { RawWindow(it.packageName, it.bounds, LiveNode(it.root)) }
        val pruned = pruner.prune(++lastId, main.packageName, windows, areas.tap, areas.swipe, searchKeyIn())
        return Result(Reading.Screen(pruned.snapshot), pruned)
    }

    /** The app that is taking text right now, if it asked for a Search key instead of Enter or Send. */
    private fun searchKeyIn(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val editor = service.inputMethod?.currentInputEditorInfo ?: return null
        val action = editor.imeOptions and (EditorInfo.IME_MASK_ACTION or EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        return editor.packageName.takeIf { action == EditorInfo.IME_ACTION_SEARCH }
    }

    private fun unavailable(reason: String) = Result(Reading.Unavailable(reason), null)

    private class Areas(
        val tap: Bounds,
        val swipe: Bounds,
    )

    private fun areas(windows: List<AccessibilityWindowInfo>): Areas {
        val metrics = service.getSystemService(WindowManager::class.java).maximumWindowMetrics
        val full = metrics.bounds.toBounds()
        val bars = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        val barInsets = metrics.windowInsets.getInsetsIgnoringVisibility(bars)
        val edgeInsets = metrics.windowInsets.getInsetsIgnoringVisibility(bars or WindowInsets.Type.systemGestures())
        val keyboardTop =
            windows
                .filter { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                .minOfOrNull { it.bounds().top }
                ?: full.bottom

        fun inside(insets: android.graphics.Insets) =
            Bounds(
                full.left + insets.left,
                full.top + insets.top,
                full.right - insets.right,
                minOf(full.bottom - insets.bottom, keyboardTop),
            )
        return Areas(inside(barInsets), inside(edgeInsets))
    }

    private fun AccessibilityWindowInfo.bounds() = Rect().also(::getBoundsInScreen).toBounds()

    private companion object {
        val ignoredTypes =
            setOf(
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
                AccessibilityWindowInfo.TYPE_INPUT_METHOD,
                AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER,
            )
    }
}
