package app.skydive.device.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

/**
 * The phone's own speech services. Speech is recognised on the phone, unless the user has said with
 * [allowOnline] that the phone's usual service, which may be online, is fine too.
 */
class PhoneVoice(
    private val context: Context,
    private val allowOnline: () -> Boolean,
) : VoiceIo {
    private val ready = CompletableDeferred<Boolean>()
    private val speaker by lazy { TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) } }

    override suspend fun speak(text: String) {
        val speaker = speaker
        if (withTimeoutOrNull(START_MS) { ready.await() } != true) return
        // Some speech engines never report that they finished.
        withTimeoutOrNull(START_MS + text.length * MS_PER_LETTER) {
            suspendCancellableCoroutine { waiting ->
                val id = UUID.randomUUID().toString()
                speaker.setOnUtteranceProgressListener(Finished(id, waiting))
                waiting.invokeOnCancellation { speaker.stop() }
                speaker.setSpeechRate(RATE)
                val started = speaker.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
                if (started != TextToSpeech.SUCCESS && waiting.isActive) waiting.resume(Unit)
            }
        }
    }

    private class Finished(
        private val id: String,
        private val waiting: CancellableContinuation<Unit>,
    ) : UtteranceProgressListener() {
        private fun finish(utterance: String?) {
            if (utterance == id && waiting.isActive) waiting.resume(Unit)
        }

        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) = finish(utteranceId)

        override fun onStop(
            utteranceId: String?,
            interrupted: Boolean,
        ) = finish(utteranceId)

        @Deprecated("Replaced by the version with an error code, but still required.")
        override fun onError(utteranceId: String?) = finish(utteranceId)

        override fun onError(
            utteranceId: String?,
            errorCode: Int,
        ) = finish(utteranceId)
    }

    override suspend fun listen(): Heard {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return Heard.Nothing("I'm not allowed to use the microphone.")
        }
        // Speech recognisers only work from the main thread.
        return withContext(Dispatchers.Main) {
            var heard: Heard = OFFLINE_MISSING
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            ) {
                heard = listen(SpeechRecognizer.createOnDeviceSpeechRecognizer(context))
            }
            if (heard == OFFLINE_MISSING && allowOnline() && SpeechRecognizer.isRecognitionAvailable(context)) {
                heard = listen(SpeechRecognizer.createSpeechRecognizer(context))
            }
            heard
        }
    }

    private suspend fun listen(recognizer: SpeechRecognizer): Heard =
        try {
            withTimeoutOrNull(LISTEN_MS) {
                suspendCancellableCoroutine<Heard> { waiting ->
                    recognizer.setRecognitionListener(Listener(waiting))
                    val free = RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    recognizer.startListening(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, free),
                    )
                }
            } ?: NOTHING_HEARD
        } finally {
            recognizer.destroy()
        }

    private class Listener(
        private val waiting: CancellableContinuation<Heard>,
    ) : RecognitionListener {
        private fun finish(heard: Heard) {
            if (waiting.isActive) waiting.resume(heard)
        }

        override fun onResults(results: Bundle?) {
            val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            finish(if (best.isNullOrBlank()) NOTHING_HEARD else Heard.Words(best))
        }

        override fun onError(error: Int) =
            finish(
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NOTHING_HEARD
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                    -> OFFLINE_MISSING
                    else -> Heard.Nothing("Speech recognition didn't work (error $error).")
                },
            )

        override fun onReadyForSpeech(params: Bundle?) = Unit

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onPartialResults(partialResults: Bundle?) = Unit

        override fun onEvent(
            eventType: Int,
            params: Bundle?,
        ) = Unit
    }

    private companion object {
        /** A little faster than normal speech. */
        const val RATE = 1.2f
        const val START_MS = 3_000L
        const val MS_PER_LETTER = 120L

        /** Shorter than the time the safety gate waits for a yes. */
        const val LISTEN_MS = 10_000L
        val NOTHING_HEARD = Heard.Nothing("I didn't hear anything.")
        val OFFLINE_MISSING =
            Heard.Nothing(
                "This phone can't recognise speech offline. You can allow online speech recognition in Skydive.",
            )
    }
}
