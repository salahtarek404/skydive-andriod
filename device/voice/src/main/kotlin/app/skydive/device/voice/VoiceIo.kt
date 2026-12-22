package app.skydive.device.voice

sealed interface Heard {
    data class Words(
        val text: String,
    ) : Heard

    /** [reason] is a sentence for the user. */
    data class Nothing(
        val reason: String,
    ) : Heard
}

interface VoiceIo {
    /** Returns when the words have been spoken, or at once if the phone can't speak. */
    suspend fun speak(text: String)

    /** Listens to one sentence. */
    suspend fun listen(): Heard
}

/** Keeps the microphone allowed while other apps are in front. */
interface Microphone {
    fun open()

    fun close()
}
