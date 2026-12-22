package app.skydive.backend.official

import app.skydive.agent.BackendException
import app.skydive.agent.Observation
import app.skydive.agent.ToolCall
import app.skydive.agent.Wire
import app.skydive.proxy.Answer
import app.skydive.proxy.Conversation
import app.skydive.proxy.Model
import app.skydive.proxy.ModelException
import app.skydive.proxy.Pairing
import app.skydive.proxy.Sessions
import app.skydive.proxy.skydive
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.ktor.server.application.serverConfig
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/** Runs the app's side against the real server, over its real encrypted connection. */
class ServerBackendTest {
    @get:Rule val folder = TemporaryFolder()

    private val seen = mutableListOf<String>()
    private val model =
        Model { task ->
            object : Conversation {
                override suspend fun step(observation: Observation): Answer {
                    seen += "$task|${observation.screen}"
                    if (observation.screen == "broken") throw ModelException("The server's API key isn't valid.")
                    return Answer(Wire.Reply(listOf(ToolCall("1", "wait", JsonObject(emptyMap())))), 1)
                }
            }
        }

    private fun serving(test: suspend (link: ServerLink) -> Unit) {
        val pairing = Pairing(folder.newFolder())
        val server =
            embeddedServer(
                Netty,
                serverConfig(applicationEnvironment()) { module { skydive(Sessions(model, 100), pairing.code) } },
            ) {
                sslConnector(pairing.keyStore, Pairing.ALIAS, { pairing.password }, { pairing.password }) {
                    host = "127.0.0.1"
                    port = 0
                }
            }.start()
        try {
            runBlocking {
                val port =
                    server.engine
                        .resolvedConnectors()
                        .single()
                        .port
                test(checkNotNull(ServerLink.parse(pairing.link("127.0.0.1", port))))
            }
        } finally {
            server.stop(0, 0)
        }
    }

    private fun failure(work: suspend () -> Unit) =
        assertThrows(BackendException::class.java) { runBlocking { work() } }.message

    @Test
    fun `runs a step on the paired server`() =
        serving { link ->
            val session = ServerBackend(link).startSession("Open Maps")
            assertEquals(
                "wait",
                session
                    .step(Observation(emptyList(), "Home"))
                    .toList()
                    .single()
                    .name,
            )
            assertEquals(listOf("Open Maps|Home"), seen)
            assertEquals(
                "The server's API key isn't valid.",
                failure { session.step(Observation(emptyList(), "broken")).toList() },
            )
            session.endSession()
            assertEquals("That task has ended.", failure { session.step(Observation(emptyList(), "Home")).toList() })
        }

    @Test
    fun `ending a task doesn't wait for a slow server`() {
        val release = CountDownLatch(1)
        val server =
            MockServer { exchange ->
                if (exchange.requestMethod == "DELETE") release.await(5, TimeUnit.SECONDS)
                val body = """{"session":"1"}""".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        server.use {
            runBlocking {
                val session = ServerBackend(it.link).startSession("Open Maps")
                val took = measureTimeMillis { session.endSession() }
                assertTrue("took $took ms", took < 2_000)
                release.countDown()
            }
        }
    }

    /** A plain local server, for tests of timing. */
    private class MockServer(
        handle: (HttpExchange) -> Unit,
    ) : AutoCloseable {
        private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val link: ServerLink

        init {
            http.createContext("/") { handle(it) }
            http.start()
            link = ServerLink("http://127.0.0.1:${http.address.port}", "code", null)
        }

        override fun close() = http.stop(0)
    }

    @Test
    fun `sends nothing to a server with another certificate`() =
        serving { link ->
            val other = Pairing(folder.newFolder()).fingerprint
            for (certificate in listOf(other, null)) {
                val message = failure { ServerBackend(link.copy(certificate = certificate)).startSession("Secret") }
                assertTrue(message, "paired with" in message)
            }
            assertTrue(seen.isEmpty())
        }

    @Test
    fun `explains a wrong code and a server that is off`() {
        lateinit var used: ServerLink
        serving { link ->
            used = link
            assertTrue("paired" in failure { ServerBackend(link.copy(code = "wrong")).startSession("Hi") })
        }
        assertTrue("running" in failure { ServerBackend(used).startSession("Hi") })
    }

    @Test
    fun `accepts only complete links to encrypted servers`() {
        assertEquals("my.host", ServerLink.parse(" skydive://pair?url=https%3A%2F%2Fmy.host&code=abc ")?.host)
        val bad =
            listOf(
                "",
                "https://my.host",
                "skydive://pair?url=http%3A%2F%2Fmy.host&code=abc",
                "skydive://pair?url=https%3A%2F%2Fmy.host",
                "skydive://pair?url=https%3A%2F%2Fgood.host%40evil.host&code=abc",
                "skydive://pair?url=https%3A%2F%2Fmy.host&code=a%0Ab",
                "skydive://pair?url=https%3A%2F%2Fmy.host&code=abc&cert=c2hvcnQ",
                "skydive://pair?url=%zz&code=abc",
            )
        for (link in bad) assertNull(link, ServerLink.parse(link))
    }
}
