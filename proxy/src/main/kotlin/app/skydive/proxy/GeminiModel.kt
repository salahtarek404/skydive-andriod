package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Prompt
import app.skydive.agent.ToolCall
import app.skydive.agent.ToolResult
import app.skydive.agent.Tools
import app.skydive.agent.Wire
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.time.withTimeoutOrNull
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
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** Gemini through Google's official REST API. Runs none of the tools: the phone does, behind its gate. */
class GeminiModel(
    private val key: String,
    /** The first is used until it is too slow, too busy or used up. Then the next takes over the task. */
    private val models: List<String> = DEFAULT_MODELS,
    private val server: String = "https://generativelanguage.googleapis.com",
    private val patience: Duration = Duration.ofSeconds(20),
    /** How long a model may think before the next one is asked as well. */
    private val headStart: Duration = Duration.ofSeconds(7),
    /** The longest the last model gets for one request. A request that hangs is better asked again. */
    private val lastPatience: Duration = Duration.ofSeconds(12),
) : Model {
    private val client =
        HttpClient
            .newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT)
            .build()

    /** Models that just failed, so that the next tasks don't wait for them too. */
    private val restUntil = ConcurrentHashMap<String, Long>()

    override fun start(task: String): Conversation = GeminiConversation(task)

    private fun awake(model: String) = now() >= (restUntil[model] ?: 0)

    /** What was sent and what came back. The answer returns unchanged, because Gemini signs parts of it. */
    private class Turn(
        val results: List<ToolResult>,
        val answer: JsonObject,
        val model: String,
    ) {
        /** Only the model that signed an answer can check it. Google defines this value for other models. */
        fun answerFor(model: String): JsonObject {
            if (model == this.model) return answer
            val parts =
                answer.list("parts").map { part ->
                    val fields = part as? JsonObject
                    if (fields == null || SIGNATURE !in fields) part else JsonObject(fields + (SIGNATURE to UNSIGNED))
                }
            return JsonObject(answer + ("parts" to JsonArray(parts)))
        }
    }

    private class Asked(
        val name: String,
        val id: String?,
    )

    private inner class GeminiConversation(
        private val task: String,
    ) : Conversation {
        private val history = mutableListOf<Turn>()
        private val asked = mutableMapOf<String, Asked>()
        private var losses = 0
        private var current = models.indices.firstOrNull { awake(models[it]) } ?: models.lastIndex

        override suspend fun step(observation: Observation): Answer {
            var tokens = 0L
            val deadline = now() + STEP_MS
            repeat(TRIES) {
                val (model, response) = ask(observation, deadline)
                tokens += cost(response.obj("usageMetadata"))
                val candidate = response.list("candidates").firstOrNull() as? JsonObject
                stopProblem(response, candidate)?.let { throw ModelException(it) }
                val content = candidate.obj("content")
                val reply = read(content)
                // A broken call or an empty answer. None of it is used, and asking again can work.
                if (candidate.text("finishReason") != "STOP" || (reply.calls.isEmpty() && reply.message.isEmpty())) {
                    return@repeat
                }
                history += Turn(observation.results, checkNotNull(content), model)
                return Answer(reply.copy(model = model), tokens)
            }
            throw ModelException("The AI's answer didn't make sense. Please try again.")
        }

        private suspend fun ask(
            observation: Observation,
            deadline: Long,
        ): Pair<String, JsonObject> {
            var wentBack = false
            while (true) {
                val (model, outcome) = race(observation, deadline)
                val failure =
                    when (outcome) {
                        is Outcome.Answered -> return model to outcome.json
                        is Outcome.Failed -> outcome
                    }
                val left = deadline - now()
                when {
                    failure.tryOther && models.getOrNull(current + 1)?.let(::awake) == true && left > SHORTEST_MS -> {
                        restUntil[model] = now() + REST_MS
                        current++
                        log.info("Switching to {} for this task.", models[current])
                    }
                    failure.pause != null && left - failure.pause > SHORTEST_MS -> {
                        delay(failure.pause)
                        // Both are struggling, and the first may have recovered by now.
                        if (failure.tryOther) current = 0
                    }
                    // The first model may only have been resting, and can still work when this one is used up.
                    failure.tryOther && current > 0 && !wentBack && left > SHORTEST_MS -> {
                        restUntil[model] = now() + REST_MS
                        current = 0
                        wentBack = true
                    }
                    else -> throw ModelException(failure.message, failure.cause)
                }
            }
        }

        /**
         * Asks the current model, and the next one too when there is no answer after [headStart]. The first
         * good answer wins. A model that loses twice in a row hands over the rest of the task.
         */
        private suspend fun race(
            observation: Observation,
            deadline: Long,
        ): Pair<String, Outcome> =
            coroutineScope {
                suspend fun answer(model: String) = model to send(model, body(observation, model), deadline)
                val main = models[current]
                val first = async { answer(main) }
                // One that just failed to answer isn't worth waiting for.
                val backup = models.getOrNull(current + 1)?.takeIf(::awake)
                val early = if (backup == null) first.await() else withTimeoutOrNull(headStart) { first.await() }
                if (early != null || backup == null) {
                    losses = 0
                    return@coroutineScope early ?: first.await()
                }
                val second = async { answer(backup) }
                var winner =
                    select {
                        first.onAwait { it }
                        second.onAwait { it }
                    }
                if (winner.second is Outcome.Failed) {
                    val other = if (winner.first == main) second.await() else first.await()
                    val failed = listOf(winner, other).firstOrNull { it.first == backup && it.second is Outcome.Failed }
                    if (failed != null) restUntil[backup] = now() + REST_MS
                    // With no answer at all, the main model's own reason decides what happens next.
                    winner =
                        listOf(winner, other).firstOrNull { it.second is Outcome.Answered }
                            ?: listOf(winner, other).first { it.first == main }
                }
                coroutineContext.cancelChildren()
                losses = if (winner.first == main) 0 else losses + 1
                if (losses >= MAX_LOSSES && winner.second is Outcome.Answered) {
                    restUntil[main] = now() + REST_MS
                    current++
                    losses = 0
                    log.info("Switching to {} for this task.", backup)
                }
                winner
            }

        /** Only the newest screen is sent. Older ones cost a lot and say nothing about the present. */
        private fun body(
            observation: Observation,
            model: String,
        ) = buildJsonObject {
            putJsonObject(
                "systemInstruction",
            ) { putJsonArray("parts") { addJsonObject { put("text", Prompt.core) } } }
            putJsonArray("contents") {
                history.forEachIndexed { index, turn ->
                    add(user(turn.results, null, index == 0))
                    add(turn.answerFor(model))
                }
                add(user(observation.results, observation.screen, history.isEmpty(), observation.picture))
            }
            putJsonArray("tools") { addJsonObject { put("functionDeclarations", tools) } }
            putJsonObject("toolConfig") { putJsonObject("functionCallingConfig") { put("mode", "VALIDATED") } }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", MAX_OUTPUT)
                // The Lite models answer fastest at their lowest level. The others don't offer it.
                val thinking = if (model.endsWith("-lite")) "MINIMAL" else "LOW"
                putJsonObject("thinkingConfig") { put("thinkingLevel", thinking) }
            }
        }

        private fun user(
            results: List<ToolResult>,
            screen: String?,
            first: Boolean,
            picture: String? = null,
        ) = buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                if (results.isEmpty()) {
                    val start = if (first) "The owner's task: $task" else Prompt.NUDGE
                    addJsonObject { put("text", if (screen == null) start else "$start\n\n$screen") }
                    picture?.let { add(inline(it)) }
                }
                results.forEachIndexed { index, result ->
                    // Words next to the results would start a new turn, so the screen travels inside the last one.
                    addJsonObject {
                        put(
                            "functionResponse",
                            response(
                                result,
                                screen.takeIf { index == results.lastIndex },
                                picture.takeIf { index == results.lastIndex },
                            ),
                        )
                    }
                }
            }
        }

        private fun response(
            result: ToolResult,
            screen: String?,
            picture: String?,
        ) = buildJsonObject {
            val call = asked[result.callId]
            put("name", call?.name.orEmpty())
            call?.id?.let { put("id", it) }
            putJsonObject("response") {
                put(if (result.isError) "error" else "output", result.text)
                if (screen != null) put("screen", screen)
            }
            // A picture that belongs to a result travels inside it.
            picture?.let { putJsonArray("parts") { add(inline(it)) } }
        }

        private fun inline(jpeg: String) =
            buildJsonObject {
                putJsonObject("inlineData") {
                    put("mimeType", "image/jpeg")
                    put("data", jpeg)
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

    private sealed interface Outcome {
        class Answered(
            val json: JsonObject,
        ) : Outcome

        /** [pause] is how long to wait before asking again, or null if that won't help. */
        class Failed(
            val message: String,
            val tryOther: Boolean,
            val pause: Long? = null,
            val cause: Throwable? = null,
        ) : Outcome
    }

    private suspend fun send(
        model: String,
        body: JsonObject,
        deadline: Long,
    ): Outcome {
        val started = now()
        // The last model gets longer, because there is none after it.
        val last = model == models.last()
        val left = Duration.ofMillis(maxOf(deadline - started, 1))
        val sent = body.toString()
        val request =
            HttpRequest
                .newBuilder(URI("$server/v1beta/models/$model:generateContent"))
                .timeout(minOf(left, if (last) lastPatience else patience))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", key)
                .POST(HttpRequest.BodyPublishers.ofString(sent))
                .build()
        var result = "no answer"
        try {
            val response = client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
            val json = parse(response.body())
            val status = response.statusCode()
            result = "$status"
            if (status == OK) return Outcome.Answered(json)
            val busy = status == BUSY || status == OVERLOADED || status == TIMED_OUT
            return Outcome.Failed(explain(status, json), busy || status == NO_MODEL, pause(status, json))
        } catch (error: HttpConnectTimeoutException) {
            return Outcome.Failed("The server can't reach the AI.", tryOther = false, cause = error)
        } catch (error: HttpTimeoutException) {
            val slow = "Gemini took too long to answer. Please try again."
            return Outcome.Failed(slow, tryOther = true, pause = 0, cause = error)
        } catch (error: IOException) {
            return Outcome.Failed("The server can't reach the AI.", tryOther = false, cause = error)
        } finally {
            log.info("{}: {} after {} ms, {} characters sent", model, result, now() - started, sent.length)
        }
    }

    /** Asks each model for one word, so a bad key or a slow model shows up before a task starts. */
    suspend fun check(): List<String> =
        models.map { model ->
            val body =
                buildJsonObject {
                    putJsonArray("contents") {
                        addJsonObject {
                            put("role", "user")
                            putJsonArray("parts") { addJsonObject { put("text", "Reply with OK.") } }
                        }
                    }
                }
            val started = now()
            when (val outcome = send(model, body, started + patience.toMillis())) {
                is Outcome.Answered -> "$model works. It answered in ${now() - started} ms."
                is Outcome.Failed -> {
                    restUntil[model] = now() + REST_MS
                    "$model doesn't work right now: ${outcome.message}"
                }
            }
        }

    internal companion object {
        val DEFAULT_MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash")
        private const val SIGNATURE = "thoughtSignature"
        private val UNSIGNED = JsonPrimitive("skip_thought_signature_validator")
        private val log = LoggerFactory.getLogger("skydive")
        private const val MAX_OUTPUT = 8_000
        private const val TRIES = 2
        private const val MAX_LOSSES = 2
        private const val OK = 200
        private const val BUSY = 429
        private const val OVERLOADED = 503
        private const val TIMED_OUT = 504
        private const val NO_MODEL = 404
        private const val OVERLOADED_PAUSE_MS = 3_000L

        /** Nobody waits longer than this for one step. The phone itself gives up after 90 seconds. */
        private const val STEP_MS = 70_000L
        private const val REST_MS = 5 * 60 * 1000L
        private const val SHORTEST_MS = 5_000L
        private val CONNECT: Duration = Duration.ofSeconds(10)

        private fun now() = System.nanoTime() / 1_000_000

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
                status == OVERLOADED || status == TIMED_OUT -> OVERLOADED_PAUSE_MS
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
                status == NO_MODEL -> "The server's Gemini model doesn't exist."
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
