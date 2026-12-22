/*
 * Ported to Kotlin from NavigationFeedback in GlideCommands.swift in skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 * Changed: waits for accessibility events to go quiet instead of comparing video frames.
 */
package app.skydive.core.commands

/**
 * Decides when the screen has settled after an action, and refuses commands that were
 * chosen before the settled screen was published. All times are monotonic milliseconds.
 */
class FreshScreen(
    private val quietMs: Long = 300,
    private val minimumMs: Long = 120,
    /** Music players and videos never go quiet, so this is what each step costs there. */
    private val timeoutMs: Long = 1200,
) {
    private var actedAt: Long? = null
    private var lastChange = Long.MIN_VALUE
    private var publishedAt = Long.MIN_VALUE

    @Synchronized
    fun acted(now: Long) {
        actedAt = now
    }

    @Synchronized
    fun changed(now: Long) {
        if (now > lastChange) lastChange = now
    }

    /** True once the screen may be read: it went quiet, or it never will and the wait ran out. */
    @Synchronized
    fun settled(now: Long): Boolean {
        val since = actedAt ?: return true
        val elapsed = now - since
        if (elapsed < minimumMs) return false
        if (elapsed >= timeoutMs) return true
        return now - maxOf(lastChange, since) >= quietMs
    }

    @Synchronized
    fun published(now: Long) {
        actedAt = null
        publishedAt = now
    }

    /** False for a command that arrived while an action was settling or before the newest screen. */
    @Synchronized
    fun accepts(arrival: Long): Boolean = actedAt == null && arrival >= publishedAt
}
