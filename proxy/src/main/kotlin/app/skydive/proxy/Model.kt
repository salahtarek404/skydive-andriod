package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Wire

/** One conversation with an AI model. It lives in memory only and ends with the session. */
interface Conversation {
    suspend fun step(observation: Observation): Answer
}

/** [tokens] is what this step cost, not counting tokens read from the cache. */
class Answer(
    val reply: Wire.Reply,
    val tokens: Long,
)

fun interface Model {
    fun start(task: String): Conversation
}

/** Something to tell the user. Never holds a key, a prompt or screen text. */
class ModelException(
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
