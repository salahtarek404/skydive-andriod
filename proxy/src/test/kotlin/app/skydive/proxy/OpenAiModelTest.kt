package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.ToolResult
import app.skydive.agent.Tools
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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

/** Checks what is sent to an OpenAI-style service and how answers are read, against a stand-in. */
class OpenAiModelTest {
    private val requests = mutableListOf<JsonObject>()
    private val answers = ArrayDeque<Pair<Int, String>>()
    private var sentKey: String? = null
    private var path = ""
    private val api =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                sentKey = exchange.requestHeaders.getFirst("Authorization")
                path = exchange.requestURI.path
                requests += Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
                val (status, body) = answers.removeFirst()
                exchange.sendResponseHeaders(status, body.encodeToByteArray().size.toLong())
                exchange.responseBody.use { it.write(body.encodeToByteArray()) }
            }
            start()
        }
    private val model = OpenAiModel("http://127.0.0.1:${api.address.port}/v1/", "test-key", "some-model")

    @After
    fun stop() = api.stop(0)

    private fun answer(
        message: String,
        finish: String = "tool_calls",
    ) = answers.add(
        200 to
            """{"choices":[{"message":$message,"finish_reason":"$finish"}],
            "usage":{"total_tokens":112,"prompt_tokens_details":{"cached_tokens":40}}}""",
    )

    private fun call(
        id: String,
        arguments: String,
    ) = """{"role":"assistant","content":null,"tool_calls":[{"id":"$id","type":"function",
        "function":{"name":"tap_node","arguments":"$arguments"}}]}"""

    private fun JsonObject.messages() = getValue("messages").jsonArray.map { it.jsonObject }

    private fun JsonObject.field(name: String) = getValue(name).jsonPrimitive.content

    @Test
    fun `sends the tools and only the newest screen, and returns answers unchanged`() {
        val chat = model.start("Open Maps")
        answer(call("a", """{\"node\":4}"""))
        answer("""{"role":"assistant","content":"Maps is open."}""", finish = "stop")
        val first = runBlocking { chat.step(Observation(emptyList(), "screen one")) }
        assertEquals(
            "4",
            first.reply.calls
                .single()
                .input
                .getValue("node")
                .jsonPrimitive.content,
        )
        assertEquals(72, first.tokens)
        val last = runBlocking { chat.step(Observation(listOf(ToolResult("a", "Done.")), "screen two")) }
        assertEquals("Maps is open.", last.reply.message)

        assertEquals("/v1/chat/completions", path)
        assertEquals("Bearer test-key", sentKey)
        assertEquals(Tools.all.size, requests[0].getValue("tools").jsonArray.size)
        val sent = requests[1].messages()
        assertEquals(listOf("system", "user", "assistant", "tool"), sent.map { it.field("role") })
        assertEquals("The owner's task: Open Maps", sent[1].field("content"))
        assertEquals("a", sent[3].field("tool_call_id"))
        assertEquals("Done.\n\nscreen two", sent[3].field("content"))
        assertFalse("screen one" in requests[1].toString())
    }

    @Test
    fun `asks again after a broken call, and when the service is busy`() {
        answers.add(503 to "{}")
        answer(call("a", "{broken"))
        answer(call("b", "{}"))
        val reply = runBlocking { model.start("Hi").step(Observation(emptyList(), "Home")) }.reply
        assertEquals("b", reply.calls.single().id)
        assertEquals(3, requests.size)
    }

    @Test
    fun `explains a refusal without repeating what the service wrote`() {
        answers.add(401 to """{"error":{"message":"private detail"}}""")
        val problem =
            assertThrows(ModelException::class.java) {
                runBlocking { model.start("Hi").step(Observation(emptyList(), "Home")) }
            }
        assertTrue(problem.message, "key was refused" in problem.message && "private" !in problem.message)
    }

    @Test
    fun `refuses to send the key or the screen unencrypted to another computer`() {
        assertThrows(IllegalArgumentException::class.java) { OpenAiModel("http://example.com/v1", "k", "m") }
        OpenAiModel("http://localhost:11434/v1", "", "m")
        OpenAiModel("https://api.example.com/v1", "k", "m")
    }
}
