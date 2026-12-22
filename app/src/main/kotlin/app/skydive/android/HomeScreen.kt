package app.skydive.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.skydive.agent.Routine

/** The number of apps the plan asks for before Phase 1 starts. */
private const val GOAL = 5

@Composable
fun HomeScreen(
    connected: Boolean,
    state: SessionState,
    routines: List<Routine>,
    link: LinkState,
    apps: List<InstalledApp>,
    candidates: List<InstalledApp>,
    licenses: () -> String,
    actions: HomeActions,
) {
    Scaffold { insets ->
        Column(
            Modifier
                .padding(insets)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
            Text(stringResource(R.string.intro))
            SetupSection(connected, actions)
            TaskSection(connected, state, link, actions)
            RoutineSection(routines, state, actions)
            StartSection(actions)
            ContactsSection(link.contacts, actions)
            BlockSection(link.blocked, apps, actions)
            TestSection(connected, state, candidates, actions)
            RecordSection(connected, state, actions)
            CommandSection(connected, state, actions)
            AboutSection(licenses)
        }
    }
}

@Composable
internal fun Section(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun SetupSection(
    connected: Boolean,
    actions: HomeActions,
) = Section(stringResource(R.string.setup_title)) {
    if (connected) {
        Text(stringResource(R.string.setup_on))
        return@Section
    }
    Text(stringResource(R.string.setup_off))
    Text(stringResource(R.string.setup_find))
    Button(actions.openAccessibility) { Text(stringResource(R.string.setup_open)) }
    Text(stringResource(R.string.setup_restricted), style = MaterialTheme.typography.bodySmall)
    TextButton(actions.openAppInfo) { Text(stringResource(R.string.setup_info)) }
    Text(stringResource(R.string.setup_advanced), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ContactsSection(
    allowed: Boolean,
    actions: HomeActions,
) = Section(stringResource(R.string.contacts_title)) {
    if (allowed) {
        Text(stringResource(R.string.contacts_on))
        TextButton(actions.openAppInfo) { Text(stringResource(R.string.setup_info)) }
    } else {
        Text(stringResource(R.string.contacts_off))
        Button(actions.allowContacts) { Text(stringResource(R.string.contacts_allow)) }
    }
}

@Composable
private fun TestSection(
    connected: Boolean,
    state: SessionState,
    candidates: List<InstalledApp>,
    actions: HomeActions,
) = Section(stringResource(R.string.test_title)) {
    // Remembers what was switched off, so newly installed apps start switched on.
    var skipped by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Text(stringResource(R.string.test_intro))
    if (candidates.isEmpty()) Text(stringResource(R.string.test_none))
    for (app in candidates) {
        val chosen = app.packageName !in skipped
        AppRow(app, chosen, state) { on ->
            skipped = if (on) skipped - app.packageName else skipped + app.packageName
        }
    }
    if (state.results.isNotEmpty()) {
        val passed = state.results.count { it.passed }
        val summary = if (passed >= GOAL) R.string.test_done else R.string.test_passed
        Text(stringResource(summary, passed, state.results.size), style = MaterialTheme.typography.titleMedium)
    }
    if (!connected) Text(stringResource(R.string.test_need_access))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.running) {
            Button(actions.stop) { Text(stringResource(R.string.test_stop)) }
        } else {
            val apps = candidates.filter { it.packageName !in skipped }
            Button({ actions.runTest(apps) }, enabled = connected && apps.isNotEmpty()) {
                Text(stringResource(R.string.test_run))
            }
            if (state.results.isNotEmpty()) {
                TextButton({ actions.share(report(state.results)) }) { Text(stringResource(R.string.test_share)) }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: InstalledApp,
    chosen: Boolean,
    state: SessionState,
    onChange: (Boolean) -> Unit,
) {
    val result = state.results.firstOrNull { it.app == app }
    val note =
        when {
            result != null -> (if (result.passed) "✓ " else "✗ ") + result.detail
            state.current == app -> stringResource(R.string.test_running)
            state.running && app in state.planned -> stringResource(R.string.test_waiting)
            else -> null
        }
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(chosen, enabled = !state.running, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(chosen, onCheckedChange = null, enabled = !state.running)
        Column {
            Text(app.name)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CommandSection(
    connected: Boolean,
    state: SessionState,
    actions: HomeActions,
) = Section(stringResource(R.string.command_title)) {
    var text by rememberSaveable { mutableStateOf("") }
    val lines = text.lines().map(String::trim).filter(String::isNotEmpty)
    Text(stringResource(R.string.command_intro))
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.command_label)) },
        minLines = 3,
    )
    Button({ actions.runCommands(lines) }, enabled = connected && !state.running && lines.isNotEmpty()) {
        Text(stringResource(R.string.command_run))
    }
    for (line in state.commandLog) Text(line)
}

@Composable
private fun AboutSection(licenses: () -> String) =
    Section(stringResource(R.string.about_title)) {
        var shown by rememberSaveable { mutableStateOf(false) }
        Text(stringResource(R.string.about_text, BuildConfig.VERSION_NAME))
        TextButton({ shown = !shown }) {
            Text(stringResource(if (shown) R.string.about_hide else R.string.about_licenses))
        }
        if (shown) Text(remember { licenses() }, style = MaterialTheme.typography.bodySmall)
    }

/** Holds app names and results only, never anything read from a screen beyond the search box's name. */
internal fun report(results: List<AppResult>): String =
    buildString {
        appendLine("Skydive ${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}")
        appendLine("Passed ${results.count { it.passed }} of ${results.size}")
        for (result in results) {
            appendLine("${if (result.passed) "PASS" else "FAIL"} ${result.app.name}: ${result.detail}")
        }
    }.trim()
