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
import app.skydive.core.safety.BlockedApps

/**
 * Apps Skydive must never read or touch, on top of the built-in list of banks and password managers. Only an
 * installed app can be added, because a mistyped name would look blocked without being so.
 */
@Composable
internal fun BlockSection(
    blocked: Set<String>,
    apps: List<InstalledApp>,
    actions: HomeActions,
) = Section(stringResource(R.string.block_title)) {
    var name by rememberSaveable { mutableStateOf("") }
    val match = AppCatalog.find(apps, name)
    val already = match != null && BlockedApps(blocked).isBlocked(match.packageName, match.name)
    Text(stringResource(R.string.block_intro), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.block_label)) },
        singleLine = true,
    )
    when {
        name.isBlank() -> Unit
        match == null -> Text(stringResource(R.string.block_none))
        already -> Text(stringResource(R.string.block_already, match.name))
        else ->
            Button({
                actions.blockApp(match.packageName)
                name = ""
            }) { Text(stringResource(R.string.block_add, match.name)) }
    }
    for (app in blocked.sorted()) {
        val shown = apps.firstOrNull { it.packageName.equals(app, ignoreCase = true) }?.name ?: app
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(shown, Modifier.weight(1f))
            TextButton({ actions.unblockApp(app) }) { Text(stringResource(R.string.block_remove)) }
        }
    }
}
