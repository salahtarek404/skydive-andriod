package app.skydive.android

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** How to start a task without opening Skydive first. */
@Composable
internal fun StartSection(actions: HomeActions) =
    Section(stringResource(R.string.start_title)) {
        Text(stringResource(R.string.start_tile))
        Text(stringResource(R.string.start_assistant))
        Button(actions.openAssistantSettings) { Text(stringResource(R.string.start_open)) }
    }
