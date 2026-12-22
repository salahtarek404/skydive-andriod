package app.skydive.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.skydive.backend.official.ServerLink

@Composable
internal fun TaskSection(
    connected: Boolean,
    state: SessionState,
    link: LinkState,
    actions: HomeActions,
) = Section(stringResource(R.string.task_title)) {
    if (link.server == null) {
        PairForm(link.offered, actions.pair)
    } else {
        TaskForm(connected, state, actions)
        Text(stringResource(R.string.task_note), style = MaterialTheme.typography.bodySmall)
        OnlineSpeech(link.onlineSpeech, actions.allowOnlineSpeech)
        Text(stringResource(R.string.task_paired, link.server.host), style = MaterialTheme.typography.bodySmall)
        TextButton(actions.unpair, enabled = !state.running) { Text(stringResource(R.string.task_unpair)) }
    }
    for (line in state.taskLog) Text(line)
}

@Composable
private fun PairForm(
    offered: String,
    pair: (String) -> Unit,
) {
    var text by rememberSaveable(offered) { mutableStateOf(offered) }
    val server = ServerLink.parse(text)
    Text(stringResource(R.string.task_pair_intro))
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.task_pair_label)) },
        isError = text.isNotBlank() && server == null,
        maxLines = 3,
    )
    if (server != null) {
        Text(stringResource(R.string.task_pair_host, server.host))
    } else if (text.isNotBlank()) {
        Text(stringResource(R.string.task_pair_bad), color = MaterialTheme.colorScheme.error)
    }
    Button({ pair(text) }, enabled = server != null) { Text(stringResource(R.string.task_pair)) }
}

@Composable
private fun TaskForm(
    connected: Boolean,
    state: SessionState,
    actions: HomeActions,
) {
    var text by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.task_label)) },
    )
    if (!connected) Text(stringResource(R.string.test_need_access))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.running) {
            Button(actions.stop) { Text(stringResource(R.string.task_stop)) }
        } else {
            Button({ actions.runTask(null) }, enabled = connected) { Text(stringResource(R.string.task_speak)) }
            OutlinedButton({ actions.runTask(text.trim()) }, enabled = connected && text.isNotBlank()) {
                Text(stringResource(R.string.task_run))
            }
        }
    }
}

@Composable
private fun OnlineSpeech(
    on: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.task_online))
            Text(stringResource(R.string.task_online_detail), style = MaterialTheme.typography.bodySmall)
        }
        Switch(on, onCheckedChange = null)
    }
}
