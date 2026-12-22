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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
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
    private suspend fun pressSend(
        vararg heard: Heard,
        tapped: suspend (String) -> Boolean = { awaitCancellation() },
    ): List<PhoneAction> {
        val phone = FakePhone()
        val answers = ArrayDeque(heard.toList())
        phone.show(APP, button("Send"))
        val voice =
            object : VoiceIo {
                override suspend fun speak(text: String) {
                    spoken += text
                }

                override suspend fun listen() = answers.removeFirstOrNull() ?: heard.last()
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
        AgentLoop(backend, phone.gated, VoiceUser(voice, { _, _ -> }, {}, tapped), ToolParser { null }).run("Send it")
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
    fun `a misheard yes is asked for again, but a no never is`() =
        runTest {
            assertEquals(1, pressSend(Heard.Words("chess"), Heard.Words("yes")).size)
            for (no in listOf("no", "no wait", "don't")) {
                assertEquals(no, emptyList<PhoneAction>(), pressSend(Heard.Words(no), Heard.Words("yes")))
            }
        }

    @Test
    fun `anything else stops it`() =
        runTest {
            val answers =
                listOf(Heard.Words("no"), Heard.Words("yes, wait"), Heard.Words("okay"), Heard.Nothing("Silence."))
            for (heard in answers) assertEquals(heard.toString(), emptyList<PhoneAction>(), pressSend(heard))
        }

    @Test
    fun `a tap on Yes counts even when nothing is heard, and a tap on No stops it`() =
        runTest {
            val silence = Heard.Nothing("Silence.")
            val yes = pressSend(silence) { delay(5_000).let { true } }
            assertEquals(1, yes.size)
            assertEquals(emptyList<PhoneAction>(), pressSend(silence) { false })
        }

    @Test
    fun `a spoken no closes the box before a late tap`() =
        runTest {
            val late = pressSend(Heard.Words("no")) { delay(1_000).let { true } }
            assertEquals(emptyList<PhoneAction>(), late)
        }

    @Test
    fun `AM or PM can be spoken, or tapped when the phone can't listen`() =
        runTest {
            fun means(words: String) = words.takeIf { it == "am" || it == "pm" }

            fun user(
                heard: Heard,
                picked: suspend (String) -> Boolean,
            ) = VoiceUser(
                object : VoiceIo {
                    override suspend fun speak(text: String) = Unit

                    override suspend fun listen() = heard
                },
                { _, _ -> },
                {},
                picked = picked,
            )
            val deaf = Heard.Nothing("I can't listen on this phone.")
            val tapped =
                user(deaf) {
                    delay(1_000)
                    true
                }
            assertEquals("pm", tapped.halfOfDay("AM or PM?", ::means))
            assertEquals("am", user(Heard.Words("am")) { awaitCancellation() }.halfOfDay("AM or PM?", ::means))
            assertEquals(null, user(deaf) { awaitCancellation() }.halfOfDay("AM or PM?", ::means))
        }
}
