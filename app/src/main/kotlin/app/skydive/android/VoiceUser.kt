package app.skydive.android

import app.skydive.agent.Consent
import app.skydive.agent.User
import app.skydive.core.safety.ConfirmationRequest
import app.skydive.core.safety.SpokenAnswer
import app.skydive.device.accessibility.PillMode
import app.skydive.device.voice.Heard
import app.skydive.device.voice.VoiceIo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** Talks with the user out loud, and shows the same words on screen. */
class VoiceUser(
    private val voice: VoiceIo,
    private val show: suspend (String, PillMode) -> Unit,
    private val log: (String) -> Unit,
    /** Shows a question with Yes and No buttons and waits for a tap. */
    private val tapped: suspend (String) -> Boolean = { awaitCancellation() },
    /** Shows AM and PM buttons and waits for a tap. True for PM. */
    private val picked: suspend (String) -> Boolean = { awaitCancellation() },
) : User {
    /** Listens for a task. Null when there was none. */
    suspend fun task(): String? =
        when (val heard = listen()) {
            is Heard.Words -> heard.text
            is Heard.Nothing -> null.also { say(heard.reason) }
        }

    override suspend fun working(status: String) = show(status, PillMode.WORKING)

    private suspend fun listen(): Heard {
        show("Listening. Speak now.", PillMode.LISTENING)
        return voice.listen().also { working("Thinking") }
    }

    override suspend fun say(text: String) {
        log(text)
        show(text, PillMode.TALKING)
        voice.speak(text)
    }

    override suspend fun ask(question: String): String {
        say(question)
        return when (val heard = listen()) {
            is Heard.Words -> heard.text.also { log("You: $it") }
            is Heard.Nothing -> "(no answer) ${heard.reason}".also(log)
        }
    }

    /**
     * AM or PM, spoken or tapped. The buttons stay up when the phone can't listen. Null when neither came.
     * [means] turns words into an answer, or null when they aren't clear.
     */
    suspend fun <T : Any> halfOfDay(
        question: String,
        means: (String) -> T?,
    ): T? {
        val answer =
            withTimeoutOrNull(ANSWER_MS) {
                coroutineScope {
                    val tap = async { means(if (picked(question)) "pm" else "am") }
                    val speech = async { spoken(question, means) ?: awaitCancellation() }
                    val first =
                        select<T?> {
                            tap.onAwait { it }
                            speech.onAwait { it }
                        }
                    coroutineContext.cancelChildren()
                    first
                }
            }
        working("Thinking")
        return answer
    }

    private suspend fun <T : Any> spoken(
        question: String,
        means: (String) -> T?,
    ): T? {
        say(question)
        return when (val heard = listen()) {
            is Heard.Words -> means(heard.text).also { log("You: ${heard.text}") }
            is Heard.Nothing -> null.also { log(heard.reason) }
        }.also { if (it == null) show("Tap AM or PM.", PillMode.TALKING) }
    }

    /**
     * Only a clear spoken yes or a tap on Yes counts, whichever comes first. Silence, noise or a missing
     * microphone still leaves time to tap, and then it is a no.
     */
    override suspend fun confirm(request: ConfirmationRequest): Consent {
        val answer =
            withTimeoutOrNull(ANSWER_MS) {
                coroutineScope {
                    val tap = async { tapped(request.question) }
                    val speech = async { hear(request) ?: awaitCancellation() }
                    val first =
                        select {
                            tap.onAwait { yes -> Consent(yes, if (yes) "yes" else "no") }
                            speech.onAwait { it }
                        }
                    coroutineContext.cancelChildren()
                    first
                }
            }
        working("Thinking")
        log(if (answer == null) "Not done. There was no answer." else "You: ${answer.words}")
        return answer ?: Consent(false)
    }

    /** Null when nothing was heard. */
    private suspend fun hear(request: ConfirmationRequest): Consent? {
        // Short, because a yes that is said while this is still being spoken can't be heard.
        say(request.question)
        show("Say yes or no, or tap a button.", PillMode.LISTENING)
        var words = (voice.listen() as? Heard.Words)?.text
        var tries = 1
        while (words != null && unclear(words) && tries++ < LISTENS) {
            show("I heard “$words”. Say yes or no, or tap.", PillMode.LISTENING)
            words = (voice.listen() as? Heard.Words)?.text
        }
        if (words == null) show("Tap Yes or No.", PillMode.TALKING)
        return words?.let { Consent(SpokenAnswer.isYes(it), it) }
    }

    /** A word or two that is neither a yes nor a no was probably misheard. */
    private fun unclear(words: String) =
        !SpokenAnswer.isYes(words) &&
            !SpokenAnswer.startsWithNo(words) &&
            words.trim().split(' ').size <= SHORT_ANSWER

    private companion object {
        /** Ends before the safety gate stops accepting an answer. */
        const val ANSWER_MS = 17_000L
        const val LISTENS = 3
        const val SHORT_ANSWER = 3
    }
}
