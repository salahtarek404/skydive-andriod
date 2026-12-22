package app.skydive.android

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import app.skydive.device.voice.MicrophoneService
import app.skydive.device.voice.PhoneVoice

/** Holds the session, so a running test survives the screen being closed or rotated. */
class SkydiveApp : Application() {
    /** True while Skydive's own screen is showing. */
    var mainShown = false

    val settings by lazy { Settings(this) }
    val routines by lazy { Routines(this) }
    val session by lazy {
        Session(
            returnToApp = ::showApp,
            voice = PhoneVoice(this, allowOnline = { settings.state.value.onlineSpeech }),
            microphone = MicrophoneService.control(this),
            people = { WhatsAppContacts.read(this) },
            locked = { getSystemService(KeyguardManager::class.java).isKeyguardLocked },
            routines = routines,
        )
    }

    private fun showApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }
}
