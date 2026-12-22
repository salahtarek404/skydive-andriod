package app.skydive.device.accessibility

import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap

/** The names people see under app icons. */
internal class AppNames(
    private val packages: PackageManager,
) {
    private val known = ConcurrentHashMap<String, String>()

    fun of(packageName: String): String =
        known.getOrPut(packageName) {
            try {
                packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                packageName
            }
        }
}
