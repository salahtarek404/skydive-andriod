package app.skydive.agent

import app.skydive.core.model.UiNode

/** Finds times on a screen, in seconds, however the clock app presents them to a screen reader. */
internal object Countdown {
    private const val SIXTY = 60
    private const val MAX_PARTS = 3
    private val digits = Regex("\\d{1,2}(?::\\d{2}){1,2}")
    private val spoken =
        Regex("(?:(\\d+) ?h[a-z]*\\W+)?(\\d+) ?m[a-z]*\\W+(?:and )?(\\d+) ?s[a-z]*", RegexOption.IGNORE_CASE)
    private val number = Regex("\\d{1,2}")

    fun times(nodes: List<UiNode>): List<Int> {
        val words = nodes.map { "${it.text} ${it.description} ${it.childText}" }
        return words.flatMap { text -> digits.findAll(text).map { inSeconds(it.value.split(':')) } } +
            words.flatMap { text ->
                spoken.findAll(text).map { inSeconds(it.groupValues.drop(1).filter(String::isNotEmpty)) }
            } +
            rows(nodes)
    }

    /**
     * Some clocks show hours, minutes and seconds as separate numbers on one line. The whole line counts,
     * so that a part of the setup dials is never taken for a running timer.
     */
    private fun rows(nodes: List<UiNode>): List<Int> =
        nodes
            .filter { number.matches(it.text.trim()) }
            .groupBy { it.bounds.center.y }
            .values
            .filter { it.size in 2..MAX_PARTS }
            .map { row -> inSeconds(row.sortedBy { it.bounds.left }.map { it.text.trim() }) }

    private fun inSeconds(parts: List<String>) = parts.fold(0) { sum, part -> sum * SIXTY + (part.toIntOrNull() ?: 0) }
}
