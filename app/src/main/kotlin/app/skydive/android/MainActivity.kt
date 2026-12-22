package app.skydive.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.skydive.device.accessibility.SkydiveService

class MainActivity : ComponentActivity() {
    private var apps by mutableStateOf(emptyList<InstalledApp>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = (application as SkydiveApp).session
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                val connection by SkydiveService.connection.collectAsStateWithLifecycle()
                val state by session.state.collectAsStateWithLifecycle()
                HomeScreen(
                    connected = connection != null,
                    state = state,
                    candidates = SelfTest.candidates(apps),
                    licenses = ::licenses,
                    actions =
                        HomeActions(
                            openAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                            openAppInfo = ::openAppInfo,
                            runTest = { chosen -> connection?.let { session.test(it, chosen) } },
                            stop = session::stop,
                            share = ::share,
                            runCommands = { lines -> connection?.let { session.commands(it, lines, apps) } },
                        ),
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        apps = AppCatalog.installed(this)
    }

    private fun openAppInfo() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    /** Opens the share sheet. The user picks where the results go, or nowhere. */
    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, getString(R.string.test_share)))
    }

    private fun licenses(): String =
        listOf("NOTICE.txt", "Apache-2.0.txt", "Diva-MIT.txt").joinToString("\n\n") { name ->
            assets.open("licenses/$name").bufferedReader().use { it.readText() }
        }
}
