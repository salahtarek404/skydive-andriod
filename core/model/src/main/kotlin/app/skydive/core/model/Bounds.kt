package app.skydive.core.model

import kotlinx.serialization.Serializable

@Serializable
data class Point(
    val x: Int,
    val y: Int,
)

/** A screen rectangle in pixels. Right and bottom are exclusive. */
@Serializable
data class Bounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0
    val area: Long get() = if (isEmpty) 0 else width.toLong() * height
    val center: Point get() = Point(left + width / 2, top + height / 2)

    operator fun contains(point: Point): Boolean = point.x in left until right && point.y in top until bottom

    fun intersect(other: Bounds): Bounds =
        Bounds(
            maxOf(left, other.left),
            maxOf(top, other.top),
            minOf(right, other.right),
            minOf(bottom, other.bottom),
        )
}
