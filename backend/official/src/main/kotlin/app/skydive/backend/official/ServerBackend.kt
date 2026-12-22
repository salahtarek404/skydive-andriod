package app.skydive.backend.official

import app.skydive.agent.AgentBackend
import app.skydive.agent.AgentSession
import app.skydive.agent.BackendException
import app.skydive.agent.Observation
import app.skydive.agent.ToolCall
import app.skydive.agent.Wire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Duration
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reaches the AI through the user's own server, which holds the API key. */
class ServerBackend(
    private val link: ServerLink,
) : AgentBackend {
    private val json = Json { ignoreUnknownKeys = true }
    private val client =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT)
            .readTimeout(ANSWER)
            // A step that reached the server must not run twice.
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .apply { link.certificate?.let { Pin.apply(this, it) } }
            .build()

    override suspend fun startSession(task: String): AgentSession {
        val started = json.decode<Wire.Started>(post("/v1/sessions", json.encodeToString(Wire.Start(task))))
        return Session("/v1/sessions/${started.session}")
    }

    private inner class Session(
        private val path: String,
    ) : AgentSession {
        @Volatile override var model = ""
            private set

        override fun step(observation: Observation): Flow<ToolCall> =
            flow {
                val reply = json.decode<Wire.Reply>(post("$path/step", json.encodeToString(observation)))
                model = reply.model
                reply.calls.forEach { emit(it) }
            }

        /**
         * Stop must feel immediate, so this waits only a moment. A slow request still goes through by itself,
         * and the server forgets idle tasks anyway, so a failure here changes nothing.
         */
        override suspend fun endSession() =
            withContext(Dispatchers.IO) {
                val answered = CompletableDeferred<Unit>()
                client.newCall(request(path).delete().build()).enqueue(
                    object : Callback {
                        override fun onFailure(
                            call: Call,
                            e: IOException,
                        ) {
                            answered.complete(Unit)
                        }

                        override fun onResponse(
                            call: Call,
                            response: Response,
                        ) {
                            response.close()
                            answered.complete(Unit)
                        }
                    },
                )
                withTimeoutOrNull(END_WAIT_MS) { answered.await() }
                Unit
            }
    }

    private fun request(path: String) =
        Request.Builder().url(link.url + path).header("Authorization", "Bearer ${link.code}")

    private suspend fun post(
        path: String,
        body: String,
    ) = send(request(path).post(body.toRequestBody(JSON)).build())

    private suspend fun send(request: Request): String =
        withContext(Dispatchers.IO) {
            try {
                client.newCall(request).await().use { response ->
                    val body = response.body.string()
                    if (!response.isSuccessful) throw BackendException(problem(body))
                    body
                }
            } catch (error: SSLException) {
                throw BackendException(
                    "This isn't the server you paired with. Pair again if you reinstalled it.",
                    error,
                )
            } catch (error: IOException) {
                throw BackendException(
                    "I can't reach your Skydive server. Is it running, and on the same Wi-Fi?",
                    error,
                )
            }
        }

    private fun problem(body: String) =
        try {
            json.decodeFromString<Wire.Problem>(body).problem
        } catch (_: SerializationException) {
            "The Skydive server had a problem."
        }

    private inline fun <reified T> Json.decode(body: String): T =
        try {
            decodeFromString<T>(body)
        } catch (error: SerializationException) {
            throw BackendException("The Skydive server sent something I don't understand.", error)
        }

    private suspend fun Call.await(): Response =
        suspendCancellableCoroutine { waiting ->
            waiting.invokeOnCancellation { cancel() }
            enqueue(
                object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) = waiting.resumeWithException(e)

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) = waiting.resume(response) { _, unused, _ -> unused.close() }
                },
            )
        }

    private companion object {
        const val END_WAIT_MS = 300L
        val JSON = "application/json".toMediaType()
        val CONNECT: Duration = Duration.ofSeconds(8)
        val ANSWER: Duration = Duration.ofSeconds(90)
    }
}
