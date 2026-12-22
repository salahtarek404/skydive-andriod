package app.skydive.agent

/** The instructions sent with every task. A new version gets a new file, so results can be compared. */
object Prompt {
    const val VERSION = "core-v3"

    /** Sent when the model answered without using a tool, which neither helps nor ends the task. */
    const val NUDGE = "Your last answer used no tool. Use one now, or call finish if the task is over."

    val core: String by lazy {
        checkNotNull(
            Prompt::class.java.getResource("/prompts/$VERSION.md"),
        ) { "The prompt file is missing." }.readText()
    }
}
