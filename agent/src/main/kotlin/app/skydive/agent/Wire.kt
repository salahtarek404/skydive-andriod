package app.skydive.agent

import kotlinx.serialization.Serializable

/** What the app and its server say to each other. */
object Wire {
    @Serializable
    data class Start(
        val task: String,
    )

    @Serializable
    data class Started(
        val session: String,
    )

    /** [message] is what the model said when it made no calls. */
    @Serializable
    data class Reply(
        val calls: List<ToolCall>,
        val message: String = "",
        /** Which model answered, so the owner can see what a slow step was waiting for. */
        val model: String = "",
    )

    @Serializable
    data class Problem(
        val problem: String,
    )
}
