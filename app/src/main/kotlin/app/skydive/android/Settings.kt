package app.skydive.android

import android.content.Context
import androidx.core.content.edit
import app.skydive.backend.official.ServerLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class Stored(
    val server: ServerLink?,
    val onlineSpeech: Boolean,
)

/** Kept in the app's private storage, which is left out of backups. */
class Settings(
    context: Context,
) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutable =
        MutableStateFlow(Stored(store.getString(SERVER, null)?.let(ServerLink::parse), store.getBoolean(ONLINE, false)))
    val state: StateFlow<Stored> = mutable.asStateFlow()

    fun pair(link: String) {
        val server = ServerLink.parse(link) ?: return
        store.edit { putString(SERVER, link) }
        mutable.update { it.copy(server = server) }
    }

    fun unpair() {
        store.edit { remove(SERVER) }
        mutable.update { it.copy(server = null) }
    }

    fun allowOnlineSpeech(allow: Boolean) {
        store.edit { putBoolean(ONLINE, allow) }
        mutable.update { it.copy(onlineSpeech = allow) }
    }

    private companion object {
        const val SERVER = "server"
        const val ONLINE = "online_speech"
    }
}
