package app.skydive.android

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import app.skydive.backend.official.ServerBackend
import app.skydive.device.accessibility.SkydiveService

/**
 * What the assistant gesture and the Quick Settings tile open. It listens for one task over whatever app is in
 * front, or stops the task that is running, and closes again without showing anything of its own.
 *
 * Nothing can be done behind a lock screen, so a locked phone is asked to unlock first. The task starts once the
 * owner has done that.
 */
class AssistActivity : Activity() {
    private var waitingForUnlock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated screen must not start listening a second time.
        if (savedInstanceState != null) {
            finish()
            return
        }
        val session = (application as SkydiveApp).session
        if (!session.state.value.running && keyguard().isKeyguardLocked) {
            // Stays open over the lock screen, because Android only asks for an unlock from a visible screen.
            waitingForUnlock = true
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            startOrStop()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!waitingForUnlock) return
        waitingForUnlock = false
        Toast.makeText(this, R.string.assist_unlock, Toast.LENGTH_LONG).show()
        keyguard().requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    // Skydive has to be back in front before the microphone may open.
                    window.decorView.post {
                        startOrStop()
                        finish()
                    }
                }

                override fun onDismissCancelled() = finish()

                override fun onDismissError() = finish()
            },
        )
    }

    private fun keyguard() = getSystemService(KeyguardManager::class.java)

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
