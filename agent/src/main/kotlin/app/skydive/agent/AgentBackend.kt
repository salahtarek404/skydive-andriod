package app.skydive.agent

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** One call the model wants to make. [input] is untrusted until [ToolParser] has checked it. */
@Serializable
data class ToolCall(
    val id: String,
    val name: String,
    val input: JsonObject,
)

@Serializable
data class ToolResult(
    val callId: String,
    val text: String,
    val isError: Boolean = false,
)

/** What the model gets each step: the results of its last calls, then the screen as it is now. */
@Serializable
data class Observation(
    val results: List<ToolResult>,
    val screen: String,
    /** A JPEG of the screen in Base64, sent only when the screen has next to no words. */
    val picture: String? = null,
)

/** A model provider. The agent loop knows nothing else about it. */
interface AgentBackend {
    suspend fun startSession(task: String): AgentSession
}

interface AgentSession {
    /** Streams the model's calls for one step. A step with no calls is asked again once. */
    fun step(observation: Observation): Flow<ToolCall>

    /** The model behind the last step, if the provider says. */
    val model: String get() = ""

    suspend fun endSession()
}

/** A provider failure to show the user as it is, such as no connection or a used-up budget. */
class BackendException(
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
