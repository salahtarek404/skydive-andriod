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
import app.skydive.core.model.Bounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shows what Skydive is doing over other apps, with a Stop button. Call from any thread. */
class StatusPill internal constructor(
    private val service: AccessibilityService,
) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var label: TextView? = null

    suspend fun show(
        text: String,
        onStop: () -> Unit,
    ) = withContext(Dispatchers.Main) {
        if (view == null) add()
        label?.text = text
        view?.findViewWithTag<View>(STOP_TAG)?.setOnClickListener { onStop() }
        Unit
    }

    suspend fun hide() = withContext(Dispatchers.Main) { remove() }

    internal fun remove() {
        view?.let(windows::removeView)
        view = null
        label = null
    }

    private fun add() {
        val message =
            TextView(service).apply {
                setTextColor(Color.WHITE)
                maxLines = 2
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        val stop =
            Button(service).apply {
                tag = STOP_TAG
                setText(R.string.stop)
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(STOP_COLOR)
            }
        val row =
            LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(4), dp(8), dp(4))
                background =
                    GradientDrawable().apply {
                        setColor(PILL_COLOR)
                        cornerRadius = dp(28).toFloat()
                    }
                addView(message)
                addView(stop)
            }
        val params =
            WindowManager.LayoutParams(
                screenWidth() - dp(32),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            )
        // At the bottom, where it doesn't cover search boxes.
        params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        params.y = dp(72)
        windows.addView(row, params)
        view = row
        label = message
    }

    private fun screenWidth(): Int =
        windows.maximumWindowMetrics.bounds.let {
            Bounds(it.left, it.top, it.right, it.bottom).width
        }

    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()

    private companion object {
        const val STOP_TAG = "stop"
        val PILL_COLOR = Color.rgb(24, 32, 46)
        val STOP_COLOR = Color.rgb(196, 58, 49)
    }
}
