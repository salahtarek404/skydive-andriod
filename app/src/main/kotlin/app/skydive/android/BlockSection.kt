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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Apps Skydive must never read or touch, on top of the built-in list of banks and password managers. */
@Composable
internal fun BlockSection(
    blocked: Set<String>,
    actions: HomeActions,
) = Section(stringResource(R.string.block_title)) {
    var name by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.block_intro), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.block_label)) },
        singleLine = true,
    )
    Button({
        actions.blockApp(name.trim())
        name = ""
    }, enabled = name.isNotBlank()) {
        Text(stringResource(R.string.block_add))
    }
    for (app in blocked.sorted()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(app, Modifier.fillMaxWidth(0.7f))
            TextButton({ actions.unblockApp(app) }) { Text(stringResource(R.string.block_remove)) }
        }
    }
}
