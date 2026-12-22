package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Prompt
import app.skydive.agent.ToolCall
import app.skydive.agent.Tools
import app.skydive.agent.Wire
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration

/**
 * Any service that speaks OpenAI's chat completions, such as DeepSeek, OpenAI, OpenRouter, Groq, Mistral or a
 * model run on this computer. Runs none of the tools: the phone does, behind its gate.
 *
 * @param url the service's address up to and including its version, such as https://api.deepseek.com
 * @param key empty for a model on this computer that needs none
 */
class OpenAiModel(
    url: String,
    private val key: String,
    private val model: String,
    /** The longest one request may take. A request that hangs is better asked again. */
    private val patience: Duration = Duration.ofSeconds(20),
) : Model {
    private val endpoint = URI(url.trim().trimEnd('/') + "/chat/completions")
    private val client =
        HttpClient
            .newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT)
            .build()

    init {
        // The key and the words on the screen must not cross a network unencrypted.
        require(endpoint.scheme == "https" || (endpoint.scheme == "http" && endpoint.host in THIS_COMPUTER)) {
            "The AI service's address must start with https://"
        }
    }

    override fun start(task: String): Conversation = Chat(task)

    /** One step: the newest screen that was sent, and the service's answer. */
    private class Turn(
        val results: List<JsonObject>,
        val answer: JsonObject,
    )

    private inner class Chat(
        private val task: String,
    ) : Conversation {
        private val history = mutableListOf<Turn>()

        // Not every model can look at pictures. One that refuses isn't sent another.
        private var blind = false

        override suspend fun step(observation: Observation): Answer {
            var tokens = 0L
            val deadline = now() + STEP_MS
            repeat(TRIES) {
                val newest = newest(observation)
                val picture = observation.picture.takeUnless { blind }
                val response =
                    try {
                        ask(body(newest + listOfNotNull(picture?.let(::look))), deadline)
                    } catch (refused: ModelException) {
                        if (picture == null || refused.message != explain(BAD_REQUEST)) throw refused
                        blind = true
                        ask(body(newest), deadline)
                    }
                tokens += cost(response["usage"] as? JsonObject)
                val choice = response.list("choices").firstOrNull() as? JsonObject
                stopProblem(choice.text("finish_reason"))?.let { throw ModelException(it) }
                val message = choice?.get("message") as? JsonObject
                val reply = message?.let(::read)
                // A broken call or an empty answer. None of it is used, and asking again can work.
                if (reply != null && (reply.calls.isNotEmpty() || reply.message.isNotEmpty())) {
                    history += Turn(withoutScreen(observation), message)
                    return Answer(reply.copy(model = model), tokens)
                }
            }
            throw ModelException("The AI's answer didn't make sense. Please try again.")
        }

        /** Only the newest screen is sent. Older ones cost a lot and say nothing about the present. */
        private fun newest(observation: Observation): List<JsonObject> {
            val screen = observation.screen
            val last = observation.results.lastIndex
            return if (last < 0) {
                listOf(said("user", "${opening()}\n\n$screen"))
            } else {
                observation.results.mapIndexed { index, result ->
                    val outcome = if (result.isError) "Error: ${result.text}" else result.text
                    tool(result.callId, if (index == last) "$outcome\n\n$screen" else outcome)
                }
            }
        }

        private fun withoutScreen(observation: Observation): List<JsonObject> =
            if (observation.results.isEmpty()) {
                listOf(said("user", opening()))
            } else {
                observation.results.map { tool(it.callId, if (it.isError) "Error: ${it.text}" else it.text) }
            }

        private fun opening() = if (history.isEmpty()) "The owner's task: $task" else Prompt.NUDGE

        private fun body(newest: List<JsonObject>) =
            buildJsonObject {
                put("model", model)
                putJsonArray("messages") {
                    add(said("system", Prompt.core))
                    history.forEach { turn ->
                        turn.results.forEach { add(it) }
                        add(turn.answer)
                    }
                    newest.forEach { add(it) }
                }
                put("tools", toolList)
            }.toString()

        /** Null when a call can't be read. */
        private fun read(message: JsonObject): Wire.Reply? {
            val calls =
                message.list("tool_calls").map { entry ->
                    val call = entry as? JsonObject
                    val function = call?.get("function") as? JsonObject
                    val input = parse(function.text("arguments").orEmpty().ifBlank { "{}" })
                    val id = call.text("id")
                    val name = function.text("name")
                    if (id == null || name == null || input == null) return null
                    ToolCall(id, name, input)
                }
            return Wire.Reply(calls, message.text("content").orEmpty().trim())
        }
    }

    private suspend fun ask(
        body: String,
        deadline: Long,
    ): JsonObject {
        while (true) {
            val outcome = send(body, deadline)
            if (outcome is Outcome.Answered) return outcome.json
            val failure = outcome as Outcome.Failed
            if (failure.pause == null || deadline - now() - failure.pause < SHORTEST_MS) {
                throw ModelException(failure.message, failure.cause)
            }
            delay(failure.pause)
        }
    }

    private sealed interface Outcome {
        class Answered(
            val json: JsonObject,
        ) : Outcome

        /** [pause] is how long to wait before asking again, or null if that won't help. */
        class Failed(
            val message: String,
            val pause: Long? = null,
            val cause: Throwable? = null,
        ) : Outcome
    }

    private suspend fun send(
        body: String,
        deadline: Long,
    ): Outcome {
        val started = now()
        val left = Duration.ofMillis(maxOf(deadline - started, 1))
        val request =
            HttpRequest
                .newBuilder(endpoint)
                .timeout(minOf(left, patience))
                .header("Content-Type", "application/json")
                .apply { if (key.isNotEmpty()) header("Authorization", "Bearer $key") }
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        var result = "no answer"
        return try {
            val response = client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
            val status = response.statusCode()
            result = "$status"
            val json = parse(response.body())
            if (status == OK && json != null) {
                Outcome.Answered(json)
            } else {
                val wait = response.headers().firstValue("retry-after").orElse(null)
                Outcome.Failed(explain(status), pause(status, wait))
            }
        } catch (error: HttpTimeoutException) {
            Outcome.Failed("The AI took too long to answer. Please try again.", pause = 0, cause = error)
        } catch (error: IOException) {
            Outcome.Failed("The server can't reach the AI.", cause = error)
        } finally {
            log.info("{}: {} after {} ms, {} characters sent", model, result, now() - started, body.length)
        }
    }

    /** Asks for one word, so a bad address, key or model name shows up before a task starts. */
    suspend fun check(): String {
        val body =
            buildJsonObject {
                put("model", model)
                putJsonArray("messages") {
                    addJsonObject {
                        put("role", "user")
                        put("content", "Reply with OK.")
                    }
                }
            }.toString()
        val started = now()
        return when (val outcome = send(body, started + patience.toMillis())) {
            is Outcome.Answered -> "$model works. It answered in ${now() - started} ms."
            is Outcome.Failed -> "$model doesn't work right now: ${outcome.message}"
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger("skydive")
        val THIS_COMPUTER = setOf("localhost", "127.0.0.1", "[::1]")
        const val TRIES = 2
        const val OK = 200
        const val BAD_REQUEST = 400
        const val BUSY = 429
        const val STEP_MS = 45_000L
        const val SHORTEST_MS = 5_000L
        const val BUSY_PAUSE_MS = 3_000L
        val CONNECT: Duration = Duration.ofSeconds(10)

        fun now() = System.nanoTime() / 1_000_000

        val toolList =
            buildJsonArray {
                for (tool in Tools.all) {
                    add(
                        buildJsonObject {
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.schema)
                            }
                        },
                    )
                }
            }

        fun said(
            role: String,
            content: String,
        ) = buildJsonObject {
            put("role", role)
            put("content", content)
        }

        /** Results can't carry pictures here, so it follows them as words of its own. */
        fun look(jpeg: String) =
            buildJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    addJsonObject {
                        put("type", "text")
                        put("text", "A picture of the same screen.")
                    }
                    addJsonObject {
                        put("type", "image_url")
                        putJsonObject("image_url") { put("url", "data:image/jpeg;base64,$jpeg") }
                    }
                }
            }

        fun tool(
            callId: String,
            content: String,
        ) = buildJsonObject {
            put("role", "tool")
            put("tool_call_id", callId)
            put("content", content)
        }

        fun parse(text: String): JsonObject? =
            try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (_: SerializationException) {
                null
            }

        fun JsonObject?.list(name: String): List<JsonElement> = this?.get(name) as? JsonArray ?: emptyList()

        fun JsonObject?.text(name: String) = (this?.get(name) as? JsonPrimitive)?.contentOrNull

        fun cost(usage: JsonObject?): Long {
            fun JsonObject?.count(name: String) = (this?.get(name) as? JsonPrimitive)?.longOrNull ?: 0
            val cached = (usage?.get("prompt_tokens_details") as? JsonObject).count("cached_tokens")
            return usage.count("total_tokens") - cached
        }

        fun stopProblem(reason: String?) =
            when (reason) {
                "content_filter" -> "The AI declined to do this task."
                "length" -> "The AI's answer was too long. Please try a smaller task."
                else -> null
            }

        fun pause(
            status: Int,
            retryAfter: String?,
        ): Long? =
            when {
                status == BUSY -> retryAfter?.toLongOrNull()?.times(1000) ?: BUSY_PAUSE_MS
                status >= 500 -> BUSY_PAUSE_MS
                else -> null
            }

        /** Says what the owner can do about it, and never repeats what the service wrote. */
        fun explain(status: Int) =
            when (status) {
                401, 403 -> "The server's API key was refused by the AI service."
                402 -> "The AI service says the account has no credit left."
                404 -> "The AI service doesn't know that address or model name."
                BAD_REQUEST, 422 -> "The AI service rejected the request. Check that the model can use tools."
                BUSY -> "The AI service's limit is reached. Please try again in a minute."
                else -> "The AI service had a problem ($status)."
            }
    }
}
