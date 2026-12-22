package app.skydive.core.commands

/**
 * Spoken tasks so plain that no model is needed: opening an app, the navigation keys and scrolling. Anything else,
 * or anything with more to it, is null and goes to the model.
 */
object InstantCommand {
    private val opening = Regex("^(?:(?:please|hey|can you|could you) )+", RegexOption.IGNORE_CASE)
    private val closing = Regex(" (?:please|for me)$", RegexOption.IGNORE_CASE)
    private val starting = Regex("^(?:run|start) ", RegexOption.IGNORE_CASE)
    private val saving =
        Regex("^save (?:that|this|it|that task|this task|the last task) as (.+)$", RegexOption.IGNORE_CASE)

    /** The words without the politeness and the full stop. */
    fun plain(task: String): String =
        task
            .trim()
            .trimEnd('.', '!', '?')
            .replace(opening, "")
            .replace(closing, "")
            .trim()

    fun parse(task: String): LocalCommand? =
        LocalCommand.parse(plain(task))?.takeUnless { it is LocalCommand.Tap || it is LocalCommand.Type }

    /** The name in "save that as morning setup", or null when nothing is to be saved. */
    fun saveAs(task: String): String? =
        saving
            .find(plain(task))
            ?.groupValues
            ?.get(1)
            ?.trim()

    /** What may be a routine's name: the words themselves, or what follows "run" or "start". */
    fun names(task: String): List<String> {
        val words = plain(task)
        return listOf(words, words.replace(starting, "")).distinct()
    }
}
