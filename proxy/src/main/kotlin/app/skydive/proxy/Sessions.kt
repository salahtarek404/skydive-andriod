package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Wire
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Keeps running tasks apart, forgets them when they end, and enforces the daily limit. */
class Sessions(
    private val model: Model,
    private val dailyTokens: Long,
    private val now: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = LocalDate::now,
) {
    private class Session(
        val conversation: Conversation,
        @Volatile var usedAt: Long,
    ) {
        val turn = Mutex()
    }

    private val open = ConcurrentHashMap<String, Session>()
    private val spent = AtomicLong()

    @Volatile private var day = today()

    fun start(task: String): String {
        checkLimit()
        open.values.removeIf { now() - it.usedAt > IDLE_MS }
        if (open.size >= MAX_OPEN) throw ModelException("Too many tasks are running.")
        val id = UUID.randomUUID().toString()
        open[id] = Session(model.start(task), now())
        return id
    }

    /** Null when there is no such session. */
    suspend fun step(
        id: String,
        observation: Observation,
    ): Wire.Reply? {
        val session = open[id] ?: return null
        return session.turn.withLock {
            checkLimit()
            session.usedAt = now()
            val answer = session.conversation.step(observation)
            spent.addAndGet(answer.tokens)
            answer.reply
        }
    }

    fun end(id: String) {
        open.remove(id)
    }

    @Synchronized
    private fun checkLimit() {
        if (today() != day) {
            day = today()
            spent.set(0)
        }
        if (spent.get() >= dailyTokens) throw ModelException("Today's AI limit is used up. It resets tomorrow.")
    }

    private companion object {
        const val IDLE_MS = 10 * 60 * 1000L
        const val MAX_OPEN = 4
    }
}
