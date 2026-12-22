package app.skydive.agent

/** The instructions sent with every task. A new version gets a new file, so results can be compared. */
object Prompt {
    const val VERSION = "core-v1"

    val core: String by lazy {
        checkNotNull(
            Prompt::class.java.getResource("/prompts/$VERSION.md"),
        ) { "The prompt file is missing." }.readText()
    }
}
