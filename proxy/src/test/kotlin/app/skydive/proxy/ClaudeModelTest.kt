package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.ToolResult
import app.skydive.agent.Tools
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** Checks what is sent to Claude and how answers are read, against a stand-in for the API. */
class ClaudeModelTest {
    private val requests = mutableListOf<JsonObject>()
    private val answers = ArrayDeque<Pair<Int, String>>()
    private val api =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                requests += Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
                val (status, body) = answers.removeFirst()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, body.encodeToByteArray().size.toLong())
                exchange.responseBody.use { it.write(body.encodeToByteArray()) }
            }
            start()
        }
    private val client =
        AnthropicOkHttpClient
            .builder()
            .baseUrl("http://127.0.0.1:${api.address.port}")
            .apiKey("test")
            .maxRetries(0)
            .build()
    private val conversation = ClaudeModel(client).start("Open Maps")

    @After
    fun stop() = api.stop(0)

    private fun answer(
        stop: String,
        content: String,
    ) = answers.add(
        200 to
            """{"id":"m","type":"message","role":"assistant","model":"claude-opus-5-6","content":[$content],
            "stop_reason":"$stop","stop_sequence":null,"usage":{"input_tokens":10,"output_tokens":5,
            "cache_creation_input_tokens":3,"cache_read_input_tokens":100}}""",
    )

    private fun step(vararg results: ToolResult) =
        runBlocking { conversation.step(Observation(results.toList(), "<untrusted_screen>Home</untrusted_screen>")) }

    @Test
    fun `sends the task, the tools and an unchanged history`() {
        val thinking = """{"type":"thinking","thinking":"","signature":"abc"}"""
        answer("tool_use", """$thinking,{"type":"tool_use","id":"t1","name":"tap_node","input":{"node":4}}""")
        answer("end_turn", """{"type":"text","text":"Maps is open."}""")

        val first = step()
        assertEquals(
            "tap_node",
            first.reply.calls
                .single()
                .name,
        )
        assertEquals(
            "4",
            first.reply.calls
                .single()
                .input
                .getValue("node")
                .jsonPrimitive.content,
        )
        assertEquals(18, first.tokens)
        assertEquals("Maps is open.", step(ToolResult("t1", "Done.")).reply.message)

        val names =
            requests[0].getValue("tools").jsonArray.map {
                it.jsonObject
                    .getValue("name")
                    .jsonPrimitive.content
            }
        assertEquals(Tools.all.map { it.name }, names)
        val before = requests[0].getValue("messages").jsonArray
        val after = requests[1].getValue("messages").jsonArray
        assertEquals(before, after.take(before.size))
        assertTrue("abc" in after[1].toString())
        val last =
            after.last().jsonObject.getValue("content").jsonArray.map {
                it.jsonObject
                    .getValue("type")
                    .jsonPrimitive.content
            }
        assertEquals(listOf("tool_result", "text"), last)
    }

    @Test
    fun `asks again when the answer breaks the schema and uses none of it`() {
        answer("schema_enforcement_failed", """{"type":"tool_use","id":"bad","name":"tap_node","input":{}}""")
        answer("tool_use", """{"type":"tool_use","id":"good","name":"wait","input":{}}""")
        assertEquals(
            "good",
            step()
                .reply.calls
                .single()
                .id,
        )
        assertEquals(requests[0].getValue("messages"), requests[1].getValue("messages"))
    }

    @Test
    fun `never runs calls from an answer that was cut short or declined`() {
        for (stop in listOf("max_tokens", "refusal")) {
            answer(stop, """{"type":"tool_use","id":"t","name":"wait","input":{}}""")
            assertThrows(ModelException::class.java) { step() }
        }
    }

    @Test
    fun `explains account problems without details`() {
        for ((status, words) in listOf(
            401 to "key isn't valid",
            402 to "needs credit",
            429 to "try again",
            529 to "529",
        )) {
            answers.add(status to """{"type":"error","error":{"type":"x","message":"private detail"}}""")
            val problem = assertThrows(ModelException::class.java) { step() }
            assertTrue(problem.message, words in problem.message && "private" !in problem.message)
        }
    }
}
