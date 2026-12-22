package app.skydive.android

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Records a real app's screen for the safety tests. The owner sees it in full before sharing it. */
@Composable
internal fun RecordSection(
    connected: Boolean,
    state: SessionState,
    actions: HomeActions,
) = Section(stringResource(R.string.record_title)) {
    Text(stringResource(R.string.record_intro), style = MaterialTheme.typography.bodySmall)
    Button(actions.recordScreen, enabled = connected && !state.running) {
        Text(stringResource(R.string.record_start))
    }
    state.recording?.let { recording ->
        Text(recording.take(PREVIEW), style = MaterialTheme.typography.bodySmall)
        TextButton({ actions.share(recording) }) { Text(stringResource(R.string.record_share)) }
    }
}

private const val PREVIEW = 4000
