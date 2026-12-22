package app.skydive.android

/** What the buttons on [HomeScreen] do. */
class HomeActions(
    val openAccessibility: () -> Unit,
    val openAppInfo: () -> Unit,
    val runTest: (List<InstalledApp>) -> Unit,
    val stop: () -> Unit,
    val share: (String) -> Unit,
    val runCommands: (List<String>) -> Unit,
    val pair: (String) -> Unit,
    val unpair: () -> Unit,
    /** Null means listen for the task first. */
    val runTask: (String?) -> Unit,
    val allowOnlineSpeech: (Boolean) -> Unit,
    val allowContacts: () -> Unit,
    val openAssistantSettings: () -> Unit,
    val blockApp: (String) -> Unit,
    val unblockApp: (String) -> Unit,
    val saveRoutine: (String) -> Unit,
    val deleteRoutine: (String) -> Unit,
    val recordScreen: () -> Unit,
)
