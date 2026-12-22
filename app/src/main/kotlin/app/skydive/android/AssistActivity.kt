package app.skydive.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import app.skydive.backend.official.ServerBackend
import app.skydive.device.accessibility.SkydiveService

/**
 * What the assistant gesture and the Quick Settings tile open. It listens for one task over whatever app is in
 * front, or stops the task that is running, and closes again without showing anything of its own.
 */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated screen must not start listening a second time.
        if (savedInstanceState == null) startOrStop()
        finish()
    }

    private fun startOrStop() {
        val app = application as SkydiveApp
        if (app.session.state.value.running) {
            app.session.stop()
            return
        }
        val connection = SkydiveService.connection.value
        val server = app.settings.state.value.server
        val microphone = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (connection == null || server == null || !microphone) {
            // Something still has to be set up, so show where.
            Toast.makeText(this, R.string.assist_setup, Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        app.session.task(
            connection,
            text = null,
            backend = ServerBackend(server),
            apps = AppCatalog.installed(this),
            // Stays in the app the owner is looking at, unless that is Skydive itself.
            fromHome = app.mainShown,
        )
    }
}
