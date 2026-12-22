package app.skydive.android

import android.content.Context
import androidx.core.content.edit
import app.skydive.agent.Routine
import app.skydive.agent.RoutineStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Saved routines, in the app's private storage, which is left out of backups. */
class Routines(
    context: Context,
) {
    private val store = context.getSharedPreferences("routines", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(Routine.decode(store.getString(KEY, null) ?: "[]"))
    val state: StateFlow<List<Routine>> = mutable.asStateFlow()

    fun named(words: String): Routine? = mutable.value.firstOrNull { it.isCalled(words) }

    /** Replaces any routine of the same name. */
    fun save(
        name: String,
        steps: List<RoutineStep>,
    ) = keep(mutable.value.filterNot { it.isCalled(name) } + Routine(name.trim(), steps))

    fun delete(name: String) = keep(mutable.value.filterNot { it.isCalled(name) })

    private fun keep(routines: List<Routine>) {
        store.edit { putString(KEY, Routine.encode(routines)) }
        mutable.value = routines
    }

    private companion object {
        const val KEY = "routines"
    }
}
