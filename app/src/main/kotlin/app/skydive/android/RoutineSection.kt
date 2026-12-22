package app.skydive.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.skydive.agent.Routine

/** Tasks the owner saved, which run again without the AI. */
@Composable
internal fun RoutineSection(
    routines: List<Routine>,
    state: SessionState,
    actions: HomeActions,
) = Section(stringResource(R.string.routine_title)) {
    var name by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.routine_intro), style = MaterialTheme.typography.bodySmall)
    if (state.canSave) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.routine_label)) },
            singleLine = true,
        )
        Button({
            actions.saveRoutine(name)
            name = ""
        }, enabled = name.isNotBlank()) { Text(stringResource(R.string.routine_save)) }
    }
    for (routine in routines) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(routine.name, Modifier.weight(1f))
            TextButton({ actions.runTask(routine.name) }, enabled = !state.running) {
                Text(stringResource(R.string.routine_run))
            }
            TextButton({ actions.deleteRoutine(routine.name) }) { Text(stringResource(R.string.block_remove)) }
        }
    }
}
