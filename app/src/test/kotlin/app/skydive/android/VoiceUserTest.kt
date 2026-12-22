package app.skydive.android

import app.skydive.agent.AgentBackend
import app.skydive.agent.AgentLoop
import app.skydive.agent.AgentSession
import app.skydive.agent.Observation
import app.skydive.agent.ToolCall
import app.skydive.agent.ToolParser
import app.skydive.core.model.PhoneAction
import app.skydive.core.safety.testing.APP
import app.skydive.core.safety.testing.FakePhone
import app.skydive.core.safety.testing.button
import app.skydive.device.voice.Heard
import app.skydive.device.voice.VoiceIo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule that matters most: nothing risky happens without a spoken yes. */
class VoiceUserTest {
    private val spoken = mutableListOf<String>()

    /** Lets the AI press Send once, and answers the question with [heard]. */
    private suspend fun pressSend(heard: Heard): List<PhoneAction> {
        val phone = FakePhone()
        phone.show(APP, button("Send"))
        val voice =
            object : VoiceIo {
                override suspend fun speak(text: String) {
                    spoken += text
                }

                override suspend fun listen() = heard
            }
        var step = 0
        val session =
            object : AgentSession {
                override fun step(observation: Observation): Flow<ToolCall> =
                    when (step++) {
                        0 -> flowOf(call("tap_node", "node", JsonPrimitive(0)))
                        else -> flowOf(call("finish", "summary", JsonPrimitive("Finished.")))
                    }

                override suspend fun endSession() = Unit
            }
        val backend =
            object : AgentBackend {
                override suspend fun startSession(task: String) = session
            }
        AgentLoop(backend, phone.gated, VoiceUser(voice, { _, _ -> }, {}), ToolParser { null }).run("Send it")
        return phone.done
    }

    private fun call(
        name: String,
        key: String,
        value: JsonPrimitive,
    ) = ToolCall("1", name, buildJsonObject { put(key, value) })

    @Test
    fun `a spoken yes lets Send through`() =
        runTest {
            assertEquals(1, pressSend(Heard.Words("Yes")).size)
            assertTrue(spoken.first(), "Send" in spoken.first())
        }

    @Test
    fun `anything else stops it`() =
        runTest {
            val answers =
                listOf(Heard.Words("no"), Heard.Words("yes, wait"), Heard.Words("okay"), Heard.Nothing("Silence."))
            for (heard in answers) assertEquals(heard.toString(), emptyList<PhoneAction>(), pressSend(heard))
        }
}
