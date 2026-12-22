package app.skydive.android

import android.app.Application
import android.content.Intent

/** Holds the session, so a running test survives the screen being closed or rotated. */
class SkydiveApp : Application() {
    val session by lazy { Session(returnToApp = ::showApp) }

    private fun showApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }
}
