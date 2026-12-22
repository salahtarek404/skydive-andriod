package app.skydive.android

import app.skydive.agent.Consent
import app.skydive.agent.User
import app.skydive.core.safety.ConfirmationRequest
import app.skydive.core.safety.SpokenAnswer
import app.skydive.device.accessibility.PillMode
import app.skydive.device.voice.Heard
import app.skydive.device.voice.VoiceIo

/** Talks with the user out loud, and shows the same words on screen. */
class VoiceUser(
    private val voice: VoiceIo,
    private val show: suspend (String, PillMode) -> Unit,
    private val log: (String) -> Unit,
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

    /** Only a clear spoken yes counts. Silence, noise or a missing microphone is a no. */
    override suspend fun confirm(request: ConfirmationRequest): Consent {
        say("${request.question} Say yes or no.")
        return when (val heard = listen()) {
            is Heard.Words -> Consent(SpokenAnswer.isYes(heard.text), heard.text).also { log("You: ${heard.text}") }
            is Heard.Nothing -> Consent(false).also { log("Not done. ${heard.reason}") }
        }
    }
}
