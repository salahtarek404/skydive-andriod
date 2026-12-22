package app.skydive.agent

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.safety.SpokenAnswer

/**
 * What the owner has turned down in this task. A no is final: the model gets no chance to ask again, however
 * it words or reaches the same thing.
 */
internal class Refusals {
    private data class Refused(
        val app: String,
        val question: String,
        val drafts: List<String>,
    )

    private val refused = mutableListOf<Refused>()

    /** True for the same question, and for any other risky step while the same unsent words are on the screen. */
    fun covers(
        question: String,
        screen: ScreenSnapshot,
    ): Boolean {
        val drafts = drafts(screen)
        return refused.any {
            it.app == screen.packageName &&
                it.drafts == drafts &&
                (it.question == question || drafts.isNotEmpty())
        }
    }

    /** Remembers a no. Returns the end of the task, or null when the answer also asked for something else. */
    fun add(
        question: String,
        screen: ScreenSnapshot,
        consent: Consent,
    ): Outcome? {
        refused += Refused(screen.packageName, question, drafts(screen))
        return when {
            consent.words.isBlank() -> Outcome(false, NO_ANSWER)
            SpokenAnswer.isPlainNo(consent.words) -> Outcome(false, STOPPED)
            else -> null
        }
    }

    private fun drafts(screen: ScreenSnapshot) =
        screen.nodes.filter { it.editable && it.text.isNotBlank() }.map { it.text.trim() }

    companion object {
        const val STOPPED = "Okay, I didn't do that. I've stopped."
        private const val NO_ANSWER = "I got no answer, so I didn't do it. I've stopped."
    }
}
