package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Prompt
import app.skydive.agent.ToolCall
import app.skydive.agent.Tools
import app.skydive.agent.Wire
import com.anthropic.client.AnthropicClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Claude through Anthropic's official SDK. Runs none of the tools: the phone does, behind its gate. */
class ClaudeModel(
    private val client: AnthropicClient,
    private val model: String = DEFAULT_MODEL,
    private val effort: BetaOutputConfig.Effort = BetaOutputConfig.Effort.LOW,
) : Model {
    override fun start(task: String): Conversation = ClaudeConversation(task)

    private inner class ClaudeConversation(
        private val task: String,
    ) : Conversation {
        // Only ever added to. Claude checks that earlier turns come back unchanged.
        private val history = mutableListOf<BetaMessageParam>()

        override suspend fun step(observation: Observation): Answer {
            val turn = userTurn(observation)
            var tokens = 0L
            repeat(TRIES) {
                val message = send(history + turn)
                tokens +=
                    message.usage().let {
                        it.inputTokens() + it.outputTokens() +
                            it.cacheCreationInputTokens().orElse(
                                0,
                            )
                    }
                val stop = message.stopReason().orElse(null)
                // The output didn't fit the tools' schemas. None of it may be used, and asking again can work.
                if (stop == SCHEMA_FAILED) return@repeat
                history += turn
                history += message.toParam()
                return Answer(read(message, stop), tokens)
            }
            throw ModelException("The AI's answer didn't make sense. Please try again.")
        }

        private fun userTurn(observation: Observation): BetaMessageParam {
            val blocks =
                buildList {
                    observation.results.forEach { result ->
                        add(
                            BetaContentBlockParam.ofToolResult(
                                BetaToolResultBlockParam
                                    .builder()
                                    .toolUseId(result.callId)
                                    .content(result.text)
                                    .isError(result.isError)
                                    .build(),
                            ),
                        )
                    }
                    if (history.isEmpty()) {
                        add(text("The owner's task: $task"))
                    } else if (observation.results.isEmpty()) {
                        add(text(Prompt.NUDGE))
                    }
                    add(text(observation.screen))
                    observation.picture?.let { add(image(it)) }
                }
            return BetaMessageParam.ofUserOfContentBlockParams(blocks)
        }

        private fun image(jpeg: String) =
            BetaContentBlockParam.ofImage(
                BetaImageBlockParam
                    .builder()
                    .source(
                        BetaBase64ImageSource
                            .builder()
                            .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                            .data(jpeg)
                            .build(),
                    ).build(),
            )

        private fun text(text: String) = BetaContentBlockParam.ofText(BetaTextBlockParam.builder().text(text).build())
    }

    private suspend fun send(messages: List<BetaMessageParam>): BetaMessage {
        val params =
            MessageCreateParams
                .builder()
                .model(model)
                .maxTokens(MAX_OUTPUT)
                .system(Prompt.core)
                .outputConfig(BetaOutputConfig.builder().effort(effort).build())
                .cacheControl(BetaCacheControlEphemeral.builder().build())
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .messages(messages)
        tools.forEach(params::addTool)
        return try {
            runInterruptible(Dispatchers.IO) { client.beta().messages().create(params.build()) }
        } catch (error: AnthropicException) {
            throw ModelException(explain(error), error)
        }
    }

    internal companion object {
        const val DEFAULT_MODEL = "claude-opus-5-6"
        private const val MAX_OUTPUT = 16_000L
        private const val TRIES = 2
        private val SCHEMA_FAILED = BetaStopReason.of("schema_enforcement_failed")

        private val tools: List<BetaTool> =
            Tools.all.map { tool ->
                BetaTool
                    .builder()
                    .name(tool.name)
                    .description(tool.description)
                    .strict(true)
                    .inputSchema(
                        BetaTool.InputSchema
                            .builder()
                            .properties(JsonValue.from(plain(tool.schema.getValue("properties"))))
                            .required((tool.schema["required"] as JsonArray).map { (it as JsonPrimitive).content })
                            .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                            .build(),
                    ).build()
            }

        internal fun read(
            message: BetaMessage,
            stop: BetaStopReason?,
        ): Wire.Reply {
            val words =
                message
                    .content()
                    .mapNotNull { it.text().orElse(null)?.text() }
                    .joinToString("\n")
                    .trim()
            val problem =
                when (stop) {
                    BetaStopReason.TOOL_USE -> return Wire.Reply(calls(message), words)
                    BetaStopReason.END_TURN -> return Wire.Reply(emptyList(), words)
                    BetaStopReason.REFUSAL -> "The AI declined to do this task."
                    BetaStopReason.MAX_TOKENS -> "The AI's answer was too long. Please try a smaller task."
                    else -> "The AI stopped unexpectedly."
                }
            throw ModelException(problem)
        }

        private fun calls(message: BetaMessage): List<ToolCall> =
            message.content().mapNotNull { it.toolUse().orElse(null) }.map { use ->
                val input = json(use._input().convert(Any::class.java)) as? JsonObject
                ToolCall(use.id(), use.name(), input ?: JsonObject(emptyMap()))
            }

        /** Says what the owner can do about it. Details stay in the server's log. */
        internal fun explain(error: AnthropicException): String =
            when (error) {
                is UnauthorizedException -> "The server's Claude API key isn't valid."
                is PermissionDeniedException -> "The server's Claude API key isn't allowed to use this model."
                is RateLimitException -> "The AI is busy or its limit is reached. Please try again in a minute."
                is AnthropicIoException -> "The server can't reach the AI."
                is AnthropicServiceException ->
                    if (error.statusCode() == PAYMENT) {
                        "The Claude API account needs credit."
                    } else {
                        "The AI service had a problem (${error.statusCode()})."
                    }
                else -> "The AI service had a problem."
            }

        private const val PAYMENT = 402

        private fun plain(json: JsonElement): Any? =
            when (json) {
                is JsonNull -> null
                is JsonObject -> json.mapValues { plain(it.value) }
                is JsonArray -> json.map(::plain)
                is JsonPrimitive ->
                    if (json.isString) json.content else json.booleanOrNull ?: json.longOrNull ?: json.doubleOrNull
            }

        private fun json(value: Any?): JsonElement =
            when (value) {
                null -> JsonNull
                is Map<*, *> -> JsonObject(value.entries.associate { "${it.key}" to json(it.value) })
                is List<*> -> JsonArray(value.map(::json))
                is Number -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                else -> JsonPrimitive("$value")
            }
    }
}
