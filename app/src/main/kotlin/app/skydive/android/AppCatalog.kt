/*
 * App lookup adapted from Actions.kt in Diva
 * (Copyright (c) 2026 Vaardan Chennupati, MIT, see licenses/Diva-MIT.txt).
 * Changed: a partial name must match exactly one app.
 */
package app.skydive.android

import android.content.Context
import android.content.Intent

data class InstalledApp(
    val name: String,
    val packageName: String,
)

object AppCatalog {
    fun installed(context: Context): List<InstalledApp> {
        val packages = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packages
            .queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.loadLabel(packages).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
            .sortedBy { it.name.lowercase() }
    }

    fun find(
        apps: List<InstalledApp>,
        name: String,
    ): InstalledApp? {
        val wanted = simple(name)
        if (wanted.isEmpty()) return null
        return apps.firstOrNull { simple(it.name) == wanted }
            ?: apps.singleOrNull { simple(it.name).startsWith(wanted) }
            ?: apps.singleOrNull { wanted in simple(it.name) }
    }

    /** Names that share a word or its start with [name], to suggest when none matched. */
    fun near(
        apps: List<InstalledApp>,
        name: String,
    ): List<String> {
        val starts =
            name
                .lowercase()
                .split(' ')
                .filter { it.length >= START }
                .map { it.take(START) }
        return apps.map { it.name }.filter { app -> starts.any { it in simple(app) } }.take(SUGGESTED)
    }

    private const val START = 3
    private const val SUGGESTED = 5

    private fun simple(name: String) = name.lowercase().filter(Char::isLetterOrDigit)
}
