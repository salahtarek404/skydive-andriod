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
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A long answer in full, over whatever app is in front. It scrolls and stays until closed. */
class AnswerCard internal constructor(
    private val service: AccessibilityService,
) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: View? = null

    suspend fun show(answer: String) =
        withContext(Dispatchers.Main) {
            remove()
            val card = build(answer)
            windows.addView(card, place())
            view = card
        }

    suspend fun hide() = withContext(Dispatchers.Main) { remove() }

    internal fun remove() {
        view?.let(windows::removeView)
        view = null
    }

    private fun build(answer: String): View {
        val message =
            TextView(service).apply {
                text = answer
                textSize = TEXT_SP
                setTextColor(Color.WHITE)
                setTextIsSelectable(true)
            }
        // Takes whatever height the Close button leaves, and scrolls inside it.
        val scroll = ScrollView(service).apply { addView(message) }
        val close =
            Button(service).apply {
                setText(R.string.close)
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(CLOSE_COLOR)
                setOnClickListener { remove() }
            }
        return LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            background =
                GradientDrawable().apply {
                    setColor(CARD_COLOR)
                    cornerRadius = dp(24).toFloat()
                }
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(close)
        }
    }

    private fun place(): WindowManager.LayoutParams {
        val screen = windows.maximumWindowMetrics.bounds
        return WindowManager
            .LayoutParams(
                screen.width() - dp(32),
                screen.height() * HEIGHT_PERCENT / 100,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                // Above the status pill, which keeps its Stop button while the answer is read out.
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(ABOVE_PILL)
            }
    }

    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()

    private companion object {
        const val TEXT_SP = 17f
        const val HEIGHT_PERCENT = 60
        const val ABOVE_PILL = 152
        val CARD_COLOR = Color.rgb(24, 32, 46)
        val CLOSE_COLOR = Color.rgb(20, 108, 67)
    }
}
