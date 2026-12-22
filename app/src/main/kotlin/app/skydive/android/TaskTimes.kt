package app.skydive.android

import app.skydive.agent.AgentBackend
import app.skydive.agent.AgentSession
import app.skydive.agent.Observation
import app.skydive.agent.ToolCall
import app.skydive.device.voice.VoiceIo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** Measures where a task's time goes: waiting for the AI, talking, or working the phone. */
class TaskTimes(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val started = clock()
    private var ai = 0L
    private var talk = 0L
    private var steps = 0
    private val models = linkedMapOf<String, Int>()

    fun summary(): String {
        val total = clock() - started
        return "Took ${seconds(total)} s: ${seconds(ai)} s waiting for the AI in $steps steps, " +
            "${seconds(talk)} s talking, ${seconds(total - ai - talk)} s using the phone." +
            models.entries.joinToString("") { " ${it.key}: ${it.value}." }
    }

    private fun seconds(ms: Long) = (ms + 500) / 1000

    fun around(backend: AgentBackend) =
        object : AgentBackend {
            override suspend fun startSession(task: String): AgentSession {
                val session = backend.startSession(task)
                return object : AgentSession by session {
                    override fun step(observation: Observation): Flow<ToolCall> =
                        flow {
                            val before = clock()
                            steps++
                            try {
                                emitAll(session.step(observation))
                                if (session.model.isNotEmpty()) models.merge(session.model, 1, Int::plus)
                            } finally {
                                ai += clock() - before
                            }
                        }
                }
            }
        }

    fun around(voice: VoiceIo) =
        object : VoiceIo {
            override suspend fun speak(text: String) = timed { voice.speak(text) }

            override suspend fun listen() = timed { voice.listen() }
        }

    private inline fun <T> timed(work: () -> T): T {
        val before = clock()
        try {
            return work()
        } finally {
            talk += clock() - before
        }
    }
}
