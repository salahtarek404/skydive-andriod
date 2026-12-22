package app.skydive.device.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.graphics.Bitmap
import android.view.Display
import app.skydive.core.safety.Picture
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/** One screenshot, shrunk for sending. It is held in memory only and never written to storage. */
internal object ScreenPhoto {
    private const val WIDTH = 720
    private const val QUALITY = 60

    /**
     * Null when Android refuses, as it does more than once a second. Apps that forbid screenshots come out
     * black.
     */
    suspend fun take(service: AccessibilityService): Picture? =
        suspendCancellableCoroutine { waiting ->
            val callback =
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val picture = shrink(screenshot)
                        if (waiting.isActive) waiting.resume(picture)
                    }

                    override fun onFailure(errorCode: Int) {
                        if (waiting.isActive) waiting.resume(null)
                    }
                }
            service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
        }

    private fun shrink(screenshot: ScreenshotResult): Picture? {
        val buffer = screenshot.hardwareBuffer
        val full =
            buffer.use { Bitmap.wrapHardwareBuffer(it, screenshot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }
                ?: return null
        val width = minOf(WIDTH, full.width)
        val small = Bitmap.createScaledBitmap(full, width, full.height * width / full.width, true)
        val jpeg = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, QUALITY, jpeg)
        return Picture(jpeg.toByteArray(), full.width, full.height)
    }
}
