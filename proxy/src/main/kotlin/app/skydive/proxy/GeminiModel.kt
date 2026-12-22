package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Prompt
import app.skydive.agent.ToolCall
import app.skydive.agent.ToolResult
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Gemini through Google's official REST API. Runs none of the tools: the phone does, behind its gate. */
class GeminiModel(
    private val key: String,
    model: String = DEFAULT_MODEL,
    server: String = "https://generativelanguage.googleapis.com",
) : Model {
    private val address = URI("$server/v1beta/models/$model:generateContent")
    private val client = HttpClient.newBuilder().connectTimeout(CONNECT).build()

    override fun start(task: String): Conversation = GeminiConversation(task)

    /** What was sent and what came back. The answer returns unchanged, because Gemini signs parts of it. */
    private class Turn(
        val results: List<ToolResult>,
        val answer: JsonObject,
    )

    private class Asked(
        val name: String,
        val id: String?,
    )

    private inner class GeminiConversation(
        private val task: String,
    ) : Conversation {
        private val history = mutableListOf<Turn>()
        private val asked = mutableMapOf<String, Asked>()

        override suspend fun step(observation: Observation): Answer {
            var tokens = 0L
            repeat(TRIES) {
                val response = send(body(observation))
                tokens += cost(response.obj("usageMetadata"))
                val candidate = response.list("candidates").firstOrNull() as? JsonObject
                stopProblem(response, candidate)?.let { throw ModelException(it) }
                val content = candidate.obj("content")
                val reply = read(content)
                // A broken call or an empty answer. None of it is used, and asking again can work.
                if (candidate.text("finishReason") != "STOP" || (reply.calls.isEmpty() && reply.message.isEmpty())) {
                    return@repeat
                }
                history += Turn(observation.results, checkNotNull(content))
                return Answer(reply, tokens)
            }
            throw ModelException("The AI's answer didn't make sense. Please try again.")
        }

        /** Only the newest screen is sent. Older ones cost a lot and say nothing about the present. */
        private fun body(observation: Observation) =
            buildJsonObject {
                putJsonObject(
                    "systemInstruction",
                ) { putJsonArray("parts") { addJsonObject { put("text", Prompt.core) } } }
                putJsonArray("contents") {
                    for (turn in history) {
                        add(user(turn.results, null))
                        add(turn.answer)
                    }
                    add(user(observation.results, observation.screen))
                }
                putJsonArray("tools") { addJsonObject { put("functionDeclarations", tools) } }
                putJsonObject("toolConfig") { putJsonObject("functionCallingConfig") { put("mode", "VALIDATED") } }
                putJsonObject("generationConfig") {
                    put("maxOutputTokens", MAX_OUTPUT)
                    putJsonObject("thinkingConfig") { put("thinkingLevel", "LOW") }
                }
            }

        private fun user(
            results: List<ToolResult>,
            screen: String?,
        ) = buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                if (results.isEmpty()) {
                    val start = "The owner's task: $task"
                    addJsonObject { put("text", if (screen == null) start else "$start\n\n$screen") }
                }
                results.forEachIndexed { index, result ->
                    // Words next to the results would start a new turn, so the screen travels inside the last one.
                    addJsonObject {
                        put(
                            "functionResponse",
                            response(result, screen.takeIf { index == results.lastIndex }),
                        )
                    }
                }
            }
        }

        private fun response(
            result: ToolResult,
            screen: String?,
        ) = buildJsonObject {
            val call = asked[result.callId]
            put("name", call?.name.orEmpty())
            call?.id?.let { put("id", it) }
            putJsonObject("response") {
                put(if (result.isError) "error" else "output", result.text)
                if (screen != null) put("screen", screen)
            }
        }

        private fun read(content: JsonObject?): Wire.Reply {
            val parts = content.list("parts").filterIsInstance<JsonObject>()
            val calls =
                parts.mapNotNull { it.obj("functionCall") }.mapIndexed { index, call ->
                    val id = call.text("id")
                    val name = call.text("name").orEmpty()
                    val key = id ?: "call-${history.size}-$index"
                    asked[key] = Asked(name, id)
                    ToolCall(key, name, call.obj("args") ?: JsonObject(emptyMap()))
                }
            val words =
                parts
                    .filter { (it["thought"] as? JsonPrimitive)?.booleanOrNull != true }
                    .mapNotNull { it.text("text") }
                    .joinToString("")
                    .trim()
            return Wire.Reply(calls, words)
        }
    }

    private suspend fun send(body: JsonObject): JsonObject {
        val request =
            HttpRequest
                .newBuilder(address)
                .timeout(ANSWER)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build()
        var waited = 0L
        while (true) {
            val response =
                try {
                    client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
                } catch (error: IOException) {
                    throw ModelException("The server can't reach the AI.", error)
                }
            val json = parse(response.body())
            if (response.statusCode() == OK) return json
            val pause = pause(response.statusCode(), json)
            if (pause == null ||
                waited + pause > MAX_WAIT_MS
            ) {
                throw ModelException(explain(response.statusCode(), json))
            }
            waited += pause
            delay(pause)
        }
    }

    internal companion object {
        const val DEFAULT_MODEL = "gemini-3.8-flash"
        private const val MAX_OUTPUT = 8_000
        private const val TRIES = 2
        private const val OK = 200
        private const val BUSY = 429
        private const val OVERLOADED = 503
        private const val OVERLOADED_PAUSE_MS = 3_000L

        /** The phone waits 90 seconds for a step, so the pauses have to fit well inside that. */
        private const val MAX_WAIT_MS = 40_000L
        private val CONNECT: Duration = Duration.ofSeconds(10)
        private val ANSWER: Duration = Duration.ofSeconds(40)

        private val tools =
            buildJsonArray {
                for (tool in Tools.all) {
                    addJsonObject {
                        put("name", tool.name)
                        put("description", tool.description)
                        put("parametersJsonSchema", tool.schema)
                    }
                }
            }

        private fun parse(body: String): JsonObject =
            try {
                Json.parseToJsonElement(body) as? JsonObject
            } catch (_: SerializationException) {
                null
            } ?: JsonObject(emptyMap())

        private fun JsonObject?.obj(name: String) = this?.get(name) as? JsonObject

        private fun JsonObject?.list(name: String): List<JsonElement> = this?.get(name) as? JsonArray ?: emptyList()

        private fun JsonObject?.text(name: String) = (this?.get(name) as? JsonPrimitive)?.contentOrNull

        private fun cost(usage: JsonObject?): Long {
            fun count(name: String) = (usage?.get(name) as? JsonPrimitive)?.longOrNull ?: 0
            return count("promptTokenCount") - count("cachedContentTokenCount") +
                count("candidatesTokenCount") + count("thoughtsTokenCount")
        }

        /** Null when the answer can be used or asking again can help. */
        private fun stopProblem(
            response: JsonObject,
            candidate: JsonObject?,
        ): String? {
            if (response.obj("promptFeedback").text("blockReason") != null) return "The AI declined to do this task."
            return when (candidate.text("finishReason")) {
                "SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION" -> "The AI declined to do this task."
                "MAX_TOKENS" -> "The AI's answer was too long. Please try a smaller task."
                else -> null
            }
        }

        private fun details(error: JsonObject) = error.obj("error").list("details").filterIsInstance<JsonObject>()

        private fun daily(error: JsonObject) =
            details(error).flatMap { it.list("violations") }.any {
                "PerDay" in (it as? JsonObject).text("quotaId").orEmpty()
            }

        /** How long to wait before asking again, or null if that won't help. */
        private fun pause(
            status: Int,
            error: JsonObject,
        ): Long? =
            when {
                status == OVERLOADED -> OVERLOADED_PAUSE_MS
                status != BUSY || daily(error) -> null
                else ->
                    details(error)
                        .firstNotNullOfOrNull { it.text("retryDelay") }
                        ?.removeSuffix("s")
                        ?.toDoubleOrNull()
                        ?.let { (it * 1000).toLong() + 500 }
            }

        /** Says what the owner can do about it, and never repeats what Google wrote. */
        internal fun explain(
            status: Int,
            error: JsonObject,
        ): String {
            val reasons = details(error).mapNotNull { it.text("reason") }
            val wrongKey = "API_KEY_INVALID" in reasons || status == 401
            return when {
                wrongKey -> "The server's Gemini API key isn't valid."
                status == 400 && error.obj("error").text("status") == "FAILED_PRECONDITION" ->
                    "Gemini's free tier isn't available for this account or country."
                status == 403 -> "The server's Gemini API key isn't allowed to use this model."
                status == 404 -> "The server's Gemini model doesn't exist."
                status == BUSY &&
                    daily(
                        error,
                    ) -> "Today's free Gemini limit is used up. It resets at midnight Pacific time."
                status == BUSY -> "Gemini's limit is reached. Please try again in a minute."
                else -> "The AI service had a problem ($status)."
            }
        }
    }
}
