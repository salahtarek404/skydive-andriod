/*
 * Ported to Kotlin from GlideCommands.swift and PhoneAgent.swift in skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 * Changed: works in Android pixels and uses the real system insets instead of
 * fixed 5.5% margins at the top and bottom.
 */
package app.skydive.core.commands

import app.skydive.core.model.Bounds
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Point
import app.skydive.core.model.ScrollDirection
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

object GestureRules {
    val swipeDurationMs = 200L..1000L

    fun tapError(
        point: Point,
        area: Bounds,
    ): String? = if (point in area) null else "The tap is outside the app area."

    fun swipeError(
        swipe: PhoneAction.Swipe,
        area: Bounds,
    ): String? =
        when {
            swipe.from == swipe.to -> "The swipe doesn't move."
            swipe.durationMs !in swipeDurationMs -> "The swipe is too fast or too slow."
            swipe.from !in area || swipe.to !in area -> "The swipe leaves the app area."
            else -> null
        }

    /** One bounded swipe per screen. Scrolling down moves the finger up. */
    fun scroll(
        direction: ScrollDirection,
        area: Bounds,
        amount: ScrollAmount = ScrollAmount.PAGE,
    ): PhoneAction.Swipe {
        val vertical = direction == ScrollDirection.UP || direction == ScrollDirection.DOWN
        val length = if (vertical) area.height else area.width
        val half = (length * amount.fraction / 2).roundToInt()
        val center = area.center
        val sign = if (direction == ScrollDirection.DOWN || direction == ScrollDirection.RIGHT) 1 else -1
        val from = if (vertical) Point(center.x, center.y + sign * half) else Point(center.x + sign * half, center.y)
        val to = if (vertical) Point(center.x, center.y - sign * half) else Point(center.x - sign * half, center.y)
        return PhoneAction.Swipe(from, to, amount.durationMs)
    }
}

enum class ScrollAmount(
    val fraction: Double,
    val durationMs: Long,
) {
    NUDGE(0.08, 230),
    PART(0.25, 230),
    PAGE(0.64, 300),
    ;

    companion object {
        /** Maps a mouse-wheel style amount to a finger distance. Null for amounts that make no sense. */
        fun of(magnitude: Double): ScrollAmount? {
            val size = abs(magnitude)
            return when {
                !size.isFinite() || size == 0.0 -> null
                size <= 3 -> NUDGE
                size <= 12 -> PART
                else -> PAGE
            }
        }
    }
}

/** A finger held down across several commands, such as picking up and moving an icon. */
class DragState(
    private val area: Bounds,
) {
    enum class Phase { BEGAN, MOVED, ENDED }

    data class Contact(
        val point: Point,
        val phase: Phase,
    )

    private var start: Point? = null
    private var current: Point? = null

    val active: Boolean get() = start != null

    val isVertical: Boolean
        get() {
            val from = start ?: return false
            val at = current ?: return false
            return abs(at.y - from.y) > abs(at.x - from.x)
        }

    fun begin(at: Point): Contact {
        check(!active) { "A drag is already in progress." }
        require(at in area) { "The drag starts outside the app area." }
        start = at
        current = at
        return Contact(at, Phase.BEGAN)
    }

    /** Splits a move into short steps. A vertical drag slows down at the end so the list doesn't fling. */
    fun move(to: Point): List<Contact> {
        val from = checkNotNull(current) { "No drag is in progress." }
        require(to in area) { "The drag leaves the app area." }
        current = to
        val dx = (to.x - from.x).toDouble()
        val dy = (to.y - from.y).toDouble()
        val steps = ceil(hypot(dx / area.width, dy / area.height) * STEPS_PER_SCREEN).toInt().coerceIn(1, MAX_STEPS)
        return (1..steps).map { step ->
            val time = step.toDouble() / steps
            val progress = if (isVertical) time * (2 - time) else time
            val x = from.x + (dx * progress).roundToInt()
            val y = from.y + (dy * progress).roundToInt()
            Contact(Point(min(x, area.right - 1), min(y, area.bottom - 1)), Phase.MOVED)
        }
    }

    fun release(): Contact {
        val at = checkNotNull(current) { "No drag is in progress." }
        cancel()
        return Contact(at, Phase.ENDED)
    }

    fun cancel() {
        start = null
        current = null
    }

    private companion object {
        const val STEPS_PER_SCREEN = 22
        const val MAX_STEPS = 12
    }
}
