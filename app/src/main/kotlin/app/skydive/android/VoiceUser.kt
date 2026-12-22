package app.skydive.android

import app.skydive.agent.User
import app.skydive.core.safety.ConfirmationRequest
import app.skydive.core.safety.SpokenAnswer
import app.skydive.device.voice.Heard
import app.skydive.device.voice.VoiceIo

/** Talks with the user out loud, and shows the same words on screen. */
class VoiceUser(
    private val voice: VoiceIo,
    private val show: suspend (String) -> Unit,
    private val log: (String) -> Unit,
) : User {
    /** Listens for a task. Null when there was none. */
    suspend fun task(): String? {
        show("Listening")
        return when (val heard = voice.listen()) {
            is Heard.Words -> heard.text
            is Heard.Nothing -> null.also { say(heard.reason) }
        }
    }

    override suspend fun say(text: String) {
        log(text)
        show(text)
        voice.speak(text)
    }

    override suspend fun ask(question: String): String {
        say(question)
        return when (val heard = voice.listen()) {
            is Heard.Words -> heard.text.also { log("You: $it") }
            is Heard.Nothing -> "(no answer) ${heard.reason}".also(log)
        }
    }

    /** Only a clear spoken yes counts. Silence, noise or a missing microphone is a no. */
    override suspend fun confirm(request: ConfirmationRequest): Boolean {
        say("${request.question} Say yes or no.")
        return when (val heard = voice.listen()) {
            is Heard.Words -> SpokenAnswer.isYes(heard.text).also { log("You: ${heard.text}") }
            is Heard.Nothing -> false.also { log("Not done. ${heard.reason}") }
        }
    }
}
