package app.skydive.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.skydive.backend.official.ServerBackend
import app.skydive.device.accessibility.SkydiveService
import android.provider.Settings as SystemSettings

class MainActivity : ComponentActivity() {
    private var apps by mutableStateOf(emptyList<InstalledApp>())
    private var offeredLink by mutableStateOf("")
    private var contacts by mutableStateOf(false)
    private var waitingTask: (() -> Unit)? = null

    // The task runs either way. Without the microphone, risky steps are refused.
    private val askForMicrophone =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            waitingTask?.invoke()
            waitingTask = null
        }

    private val askForContacts =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { contacts = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = (application as SkydiveApp).session
        val settings = (application as SkydiveApp).settings
        val routines = (application as SkydiveApp).routines
        if (savedInstanceState == null) offer(intent)
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                val connection by SkydiveService.connection.collectAsStateWithLifecycle()
                val state by session.state.collectAsStateWithLifecycle()
                val stored by settings.state.collectAsStateWithLifecycle()
                val saved by routines.state.collectAsStateWithLifecycle()
                HomeScreen(
                    connected = connection != null,
                    state = state,
                    routines = saved,
                    link = LinkState(stored.server, stored.onlineSpeech, offeredLink, stored.blocked, contacts),
                    apps = apps,
                    candidates = SelfTest.candidates(apps),
                    licenses = ::licenses,
                    actions =
                        HomeActions(
                            openAccessibility = { startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS)) },
                            openAppInfo = ::openAppInfo,
                            runTest = { chosen -> connection?.let { session.test(it, chosen) } },
                            stop = session::stop,
                            share = ::share,
                            runCommands = { lines -> connection?.let { session.commands(it, lines, apps) } },
                            pair = settings::pair,
                            unpair = {
                                offeredLink = ""
                                settings.unpair()
                            },
                            runTask = { text ->
                                val server = stored.server
                                val phone = connection
                                if (server != null && phone != null) {
                                    withMicrophone { session.task(phone, text, ServerBackend(server), apps) }
                                }
                            },
                            allowOnlineSpeech = settings::allowOnlineSpeech,
                            allowContacts = { askForContacts.launch(Manifest.permission.READ_CONTACTS) },
                            openAssistantSettings = {
                                startActivity(Intent(SystemSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                            },
                            blockApp = settings::block,
                            unblockApp = settings::unblock,
                            saveRoutine = { name ->
                                Toast.makeText(this, session.save(name.trim()), Toast.LENGTH_LONG).show()
                            },
                            deleteRoutine = routines::delete,
                            recordScreen = { connection?.let(session::record) },
                        ),
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        offer(intent)
    }

    /** Any app or website can open a pairing link, so it only fills in the box. */
    private fun offer(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) offeredLink = intent.dataString.orEmpty()
    }

    private fun withMicrophone(task: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            task()
        } else {
            waitingTask = task
            askForMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onStart() {
        super.onStart()
        (application as SkydiveApp).mainShown = true
    }

    override fun onStop() {
        (application as SkydiveApp).mainShown = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        apps = AppCatalog.installed(this)
        contacts = WhatsAppContacts.allowed(this)
    }

    private fun openAppInfo() {
        startActivity(
            Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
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
