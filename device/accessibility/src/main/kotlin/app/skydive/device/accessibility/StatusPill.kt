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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.skydive.core.model.Bounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Each mode has its own colour and sign, so a glance tells whether to wait or to speak. */
enum class PillMode { WORKING, LISTENING, TALKING }

/** Shows what Skydive is doing over other apps, with a Stop button. Call from any thread. */
class StatusPill internal constructor(
    private val service: AccessibilityService,
) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var label: TextView? = null
    private val shape = GradientDrawable()

    suspend fun show(
        text: String,
        onStop: () -> Unit,
        mode: PillMode = PillMode.WORKING,
        /** Shows a Save button as well, when there is something to save. */
        onSave: (() -> Unit)? = null,
    ) = withContext(Dispatchers.Main) {
        if (view == null) add()
        label?.text = text
        setMode(mode)
        view?.findViewWithTag<View>(SAVE_TAG)?.apply {
            visibility = shown(onSave != null)
            setOnClickListener { onSave?.invoke() }
        }
        view?.findViewWithTag<View>(STOP_TAG)?.setOnClickListener { onStop() }
        Unit
    }

    private fun setMode(mode: PillMode) {
        shape.setColor(if (mode == PillMode.LISTENING) LISTENING_COLOR else PILL_COLOR)
        view?.findViewWithTag<View>(SPINNER_TAG)?.visibility = shown(mode == PillMode.WORKING)
        view?.findViewWithTag<View>(MICROPHONE_TAG)?.visibility = shown(mode == PillMode.LISTENING)
    }

    private fun shown(yes: Boolean) = if (yes) View.VISIBLE else View.GONE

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
        val signSize = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) }
        val spinner =
            ProgressBar(service).apply {
                tag = SPINNER_TAG
                layoutParams = signSize
                indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
            }
        val microphone =
            ImageView(service).apply {
                tag = MICROPHONE_TAG
                layoutParams = signSize
                setImageResource(android.R.drawable.ic_btn_speak_now)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }
        val stop =
            Button(service).apply {
                tag = STOP_TAG
                setText(R.string.stop)
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(STOP_COLOR)
            }
        val save = saveButton()
        val row =
            LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(4), dp(8), dp(4))
                background = shape.apply { cornerRadius = dp(28).toFloat() }
                addView(spinner)
                addView(microphone)
                addView(message)
                addView(save)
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

    private fun saveButton() =
        Button(service).apply {
            tag = SAVE_TAG
            setText(R.string.save)
            visibility = View.GONE
        }

    private fun screenWidth(): Int =
        windows.maximumWindowMetrics.bounds.let {
            Bounds(it.left, it.top, it.right, it.bottom).width
        }

    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()

    private companion object {
        const val STOP_TAG = "stop"
        const val SAVE_TAG = "save"
        const val SPINNER_TAG = "spinner"
        const val MICROPHONE_TAG = "microphone"
        val LISTENING_COLOR = Color.rgb(20, 108, 67)
        val PILL_COLOR = Color.rgb(24, 32, 46)
        val STOP_COLOR = Color.rgb(196, 58, 49)
    }
}
