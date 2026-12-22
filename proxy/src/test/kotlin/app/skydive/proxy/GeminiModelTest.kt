package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.ToolResult
import app.skydive.agent.Tools
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** Checks what is sent to Gemini and how answers are read, against a stand-in for the API. */
class GeminiModelTest {
    private val requests = mutableListOf<JsonObject>()
    private val answers = ArrayDeque<Pair<Int, String>>()
    private var key: String? = null
    private val api =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                key = exchange.requestHeaders.getFirst("x-goog-api-key")
                requests += Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
                val (status, body) = answers.removeFirst()
                exchange.sendResponseHeaders(status, body.encodeToByteArray().size.toLong())
                exchange.responseBody.use { it.write(body.encodeToByteArray()) }
            }
            start()
        }
    private val conversation =
        GeminiModel(
            "test-key",
            server = "http://127.0.0.1:${api.address.port}",
        ).start("Open Maps")

    @After
    fun stop() = api.stop(0)

    private fun answer(
        parts: String,
        finish: String = "STOP",
    ) = answers.add(
        200 to
            """{"candidates":[{"content":{"role":"model","parts":[$parts]},"finishReason":"$finish"}],
            "usageMetadata":{"promptTokenCount":100,"cachedContentTokenCount":40,"candidatesTokenCount":5,"thoughtsTokenCount":7}}""",
    )

    private fun step(
        screen: String,
        vararg results: ToolResult,
    ) = runBlocking { conversation.step(Observation(results.toList(), screen)) }

    private fun JsonElement.at(vararg path: Any): JsonElement =
        path.fold(this) { json, key ->
            if (key is Int) json.jsonArray[key] else json.jsonObject.getValue(key.toString())
        }

    @Test
    fun `returns signed answers unchanged and sends only the newest screen`() {
        val signed = """{"functionCall":{"id":"g1","name":"tap_node","args":{"node":4}},"thoughtSignature":"c2ln"}"""
        answer("""$signed,{"functionCall":{"id":"g2","name":"wait","args":{}}}""")
        answer("""{"text":"hidden","thought":true},{"text":"Maps is open."}""")

        val first = step("screen one")
        assertEquals(listOf("g1", "g2"), first.reply.calls.map { it.id })
        assertEquals(
            "4",
            first.reply.calls[0]
                .input
                .at("node")
                .jsonPrimitive.content,
        )
        assertEquals(72, first.tokens)
        val last = step("screen two", ToolResult("g1", "Done."), ToolResult("g2", "Not done.", isError = true))
        assertEquals("Maps is open.", last.reply.message)
        assertTrue(last.reply.calls.isEmpty())

        assertEquals("test-key", key)
        val names =
            requests[0]
                .at(
                    "tools",
                    0,
                    "functionDeclarations",
                ).jsonArray
                .map { it.at("name").jsonPrimitive.content }
        assertEquals(Tools.all.map { it.name }, names)
        val contents = requests[1].at("contents")
        assertEquals(3, contents.jsonArray.size)
        assertEquals("The owner's task: Open Maps", contents.at(0, "parts", 0, "text").jsonPrimitive.content)
        assertEquals(Json.parseToJsonElement(signed), contents.at(1, "parts", 0))
        val results = contents.at(2, "parts")
        assertEquals(
            Json.parseToJsonElement(
                """{"functionResponse":{"name":"tap_node","id":"g1","response":{"output":"Done."}}}""",
            ),
            results.at(0),
        )
        assertEquals("screen two", results.at(1, "functionResponse", "response", "screen").jsonPrimitive.content)
        assertFalse("screen one" in contents.toString())
    }

    @Test
    fun `asks again after a broken or empty answer`() {
        answer("", finish = "MALFORMED_FUNCTION_CALL")
        answer("""{"functionCall":{"name":"wait","args":{}}}""")
        assertEquals(
            "wait",
            step("Home")
                .reply.calls
                .single()
                .name,
        )
        repeat(2) { answer("") }
        assertThrows(ModelException::class.java) { step("Home", ToolResult("call-0-0", "Waited.")) }
    }

    @Test
    fun `waits when Gemini says how long`() {
        answers.add(429 to """{"error":{"details":[{"retryDelay":"0.1s"}]}}""")
        answer("""{"functionCall":{"name":"wait","args":{}}}""")
        assertEquals(1, step("Home").reply.calls.size)
    }

    @Test
    fun `explains account problems without details`() {
        val problems =
            listOf(
                Triple(400, """"details":[{"reason":"API_KEY_INVALID"}]""", "key isn't valid"),
                Triple(400, """"status":"FAILED_PRECONDITION"""", "country"),
                Triple(
                    429,
                    """"details":[{"violations":[{"quotaId":"RequestsPerDayPerProject"}]},{"retryDelay":"1s"}]""",
                    "Today's",
                ),
                Triple(429, """"details":[{"retryDelay":"300s"}]""", "in a minute"),
                Triple(404, """"status":"NOT_FOUND"""", "doesn't exist"),
            )
        for ((status, body, words) in problems) {
            answers.add(status to """{"error":{"message":"private detail",$body}}""")
            val problem = assertThrows(ModelException::class.java) { step("Home") }
            assertTrue(problem.message, words in problem.message && "private" !in problem.message)
        }
        for (finish in listOf("SAFETY", "MAX_TOKENS")) {
            answer("""{"functionCall":{"name":"wait","args":{}}}""", finish)
            assertThrows(ModelException::class.java) { step("Home") }
        }
    }
}
