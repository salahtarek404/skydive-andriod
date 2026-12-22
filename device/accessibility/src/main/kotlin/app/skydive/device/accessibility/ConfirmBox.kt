package app.skydive.device.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Shows a risky step over other apps, with Yes and No. While it is open the driver refuses every action, and
 * the screen reader never lists it, so only a person can press its buttons.
 */
class ConfirmBox internal constructor(
    private val service: AccessibilityService,
) {
    private val windows = service.getSystemService(WindowManager::class.java)

    @Volatile
    internal var open = false
        private set

    /** Waits for a tap. Cancelling closes the box. */
    suspend fun ask(question: String): Boolean = show(question, R.string.no, R.string.yes)

    /** The same box for a choice that risks nothing. True for the right-hand button. */
    suspend fun morningOrEvening(question: String): Boolean = show(question, R.string.am, R.string.pm)

    private suspend fun show(
        question: String,
        left: Int,
        right: Int,
    ): Boolean =
        withContext(Dispatchers.Main) {
            val answer = CompletableDeferred<Boolean>()
            val view = build(question, left, right, answer)
            open = true
            try {
                windows.addView(view, place())
                answer.await()
            } finally {
                withContext(NonCancellable) {
                    if (view.isAttachedToWindow) windows.removeViewImmediate(view)
                    open = false
                }
            }
        }

    private fun build(
        question: String,
        left: Int,
        right: Int,
        answer: CompletableDeferred<Boolean>,
    ): View {
        val yes = button(right, YES_COLOR) { answer.complete(true) }
        val no = button(left, NO_COLOR) { answer.complete(false) }
        // A finger that was already on its way to something else must not press Yes.
        yes.isEnabled = false
        yes.alpha = FADED
        yes.postDelayed({
            yes.isEnabled = true
            yes.alpha = 1f
        }, YES_AFTER_MS)
        val message =
            TextView(service).apply {
                text = question
                textSize = TEXT_SP
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, dp(12))
            }
        val buttons =
            LinearLayout(service).apply {
                addView(no, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(yes, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        return LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            background =
                GradientDrawable().apply {
                    setColor(BOX_COLOR)
                    cornerRadius = dp(24).toFloat()
                }
            addView(message)
            addView(buttons)
        }
    }

    private fun button(
        words: Int,
        color: Int,
        onTap: () -> Unit,
    ) = Button(service).apply {
        setText(words)
        setTextColor(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(color)
        // Ignores a tap that came through another app's window.
        filterTouchesWhenObscured = true
        setOnClickListener { onTap() }
    }

    private fun place() =
        WindowManager
            .LayoutParams(
                windows.maximumWindowMetrics.bounds.width() - dp(32),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                // Above the status pill, which keeps its Stop button.
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(ABOVE_PILL)
            }

    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()

    private companion object {
        /** A little longer than the safety gate's shortest answer, so a tap is never too early for it. */
        const val YES_AFTER_MS = 800L
        const val FADED = 0.4f
        const val TEXT_SP = 18f
        const val ABOVE_PILL = 152
        val BOX_COLOR = Color.rgb(24, 32, 46)
        val YES_COLOR = Color.rgb(20, 108, 67)
        val NO_COLOR = Color.rgb(196, 58, 49)
    }
}
