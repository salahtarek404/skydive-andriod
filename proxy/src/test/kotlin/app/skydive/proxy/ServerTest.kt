package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.ToolCall
import app.skydive.agent.Wire
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ServerTest {
    private val seen = mutableListOf<String>()
    private var date = LocalDate.of(2026, 1, 1)

    /** Echoes one call per step and costs 60 tokens each time. */
    private val model =
        Model { task ->
            object : Conversation {
                override suspend fun step(observation: Observation): Answer {
                    seen += "$task|${observation.screen}"
                    return Answer(Wire.Reply(listOf(ToolCall("1", "wait", JsonObject(emptyMap())))), 60)
                }
            }
        }

    private fun server(test: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { skydive(Sessions(model, dailyTokens = 100, today = { date }), CODE) }
            test()
        }

    private suspend fun ApplicationTestBuilder.send(
        path: String,
        body: String,
        code: String = CODE,
    ): HttpResponse =
        client.post(path) {
            header("Authorization", "Bearer $code")
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun ApplicationTestBuilder.start(): String {
        val started = send("/v1/sessions", """{"task":"Open Maps"}""")
        return Json.decodeFromString<Wire.Started>(started.bodyAsText()).session
    }

    @Test
    fun `every route needs the pairing code`() =
        server {
            assertEquals(401, client.get("/v1/health").status.value)
            assertEquals(401, send("/v1/sessions", """{"task":"Hi"}""", code = "wrong").status.value)
            assertEquals(401, send("/v1/sessions/x/step", SCREEN, code = "").status.value)
            assertEquals(401, client.delete("/v1/sessions/x").status.value)
            assertTrue(seen.isEmpty())
        }

    @Test
    fun `runs a task and forgets it at the end`() =
        server {
            val id = start()
            val reply = Json.decodeFromString<Wire.Reply>(send("/v1/sessions/$id/step", SCREEN).bodyAsText())
            assertEquals("wait", reply.calls.single().name)
            assertEquals(listOf("Open Maps|Home"), seen)
            client.delete("/v1/sessions/$id") { header("Authorization", "Bearer $CODE") }
            assertEquals(404, send("/v1/sessions/$id/step", SCREEN).status.value)
        }

    @Test
    fun `stops at the daily limit and starts again the next day`() =
        server {
            val id = start()
            repeat(2) { assertEquals(200, send("/v1/sessions/$id/step", SCREEN).status.value) }
            val refused = send("/v1/sessions/$id/step", SCREEN)
            assertEquals(502, refused.status.value)
            assertTrue("limit" in refused.bodyAsText())
            date = date.plusDays(1)
            assertEquals(200, send("/v1/sessions/$id/step", SCREEN).status.value)
        }

    @Test
    fun `rejects tasks and screens that are too large`() =
        server {
            assertEquals(400, send("/v1/sessions", """{"task":"${"a".repeat(5000)}"}""").status.value)
            assertEquals(413, send("/v1/sessions", "a".repeat(600_000)).status.value)
            assertFalse(seen.any())
        }

    private companion object {
        const val CODE = "test-pairing-code"
        const val SCREEN = """{"results":[],"screen":"Home"}"""
    }
}
