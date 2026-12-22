package app.skydive.proxy

import app.skydive.agent.Observation
import app.skydive.agent.Prompt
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
import java.time.Duration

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
                paths += exchange.requestURI.path.substringAfterLast('/')
                val (status, body) = answers.removeFirst()
                if (status == SILENT) return@createContext
                exchange.sendResponseHeaders(status, body.encodeToByteArray().size.toLong())
                exchange.responseBody.use { it.write(body.encodeToByteArray()) }
            }
            start()
        }
    private val paths = mutableListOf<String>()
    private val conversation = model("smart").start("Open Maps")

    private fun model(vararg models: String) =
        GeminiModel("test-key", models.toList(), "http://127.0.0.1:${api.address.port}", Duration.ofMillis(300))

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
    fun `another model takes over the task when the first is slow or used up`() {
        val signed = """{"functionCall":{"id":"g1","name":"wait","args":{}},"thoughtSignature":"c2ln"}"""
        for (trouble in listOf(SILENT to "", 503 to "{}", 429 to "{}")) {
            paths.clear()
            requests.clear()
            val gemini = model("smart", "quick")
            val conversation = gemini.start("Open Maps")
            answer(signed)
            answers.add(trouble)
            repeat(2) { answer(signed) }
            repeat(3) { step ->
                val results = if (step == 0) emptyList() else listOf(ToolResult("g1", "Waited."))
                runBlocking { conversation.step(Observation(results, "Home")) }
            }
            assertEquals(listOf("smart", "smart", "quick", "quick").map { "$it:generateContent" }, paths)
            answer(signed)
            runBlocking { gemini.start("Next task").step(Observation(emptyList(), "Home")) }
            assertEquals("quick:generateContent", paths.last())
            val replaced = requests[2].at("contents", 1, "parts", 0, "thoughtSignature").jsonPrimitive.content
            assertEquals("skip_thought_signature_validator", replaced)
            assertEquals("c2ln", requests[3].at("contents", 3, "parts", 0, "thoughtSignature").jsonPrimitive.content)
        }
    }

    @Test
    fun `goes back to the first model when both are overloaded`() {
        repeat(2) { answers.add(503 to "{}") }
        answer("""{"functionCall":{"name":"wait","args":{}}}""")
        val gemini = model("smart", "quick")
        val reply = runBlocking { gemini.start("Open Maps").step(Observation(emptyList(), "Home")) }.reply
        assertEquals("smart", reply.model)
        assertEquals(listOf("smart", "quick", "smart").map { "$it:generateContent" }, paths)
    }

    @Test
    fun `asks a second model when the first is slow, and leaves a model that keeps losing`() {
        val gemini =
            GeminiModel(
                "test-key",
                listOf("smart", "quick"),
                "http://127.0.0.1:${api.address.port}",
                patience = Duration.ofSeconds(20),
                headStart = Duration.ofMillis(100),
            )
        val conversation = gemini.start("Open Maps")
        val models =
            (0..2).map { step ->
                if (step < 2) answers.add(SILENT to "")
                answer("""{"functionCall":{"id":"g1","name":"wait","args":{}},"thoughtSignature":"c2ln"}""")
                val results = if (step == 0) emptyList() else listOf(ToolResult("g1", "Waited."))
                runBlocking { conversation.step(Observation(results, "Home")) }.reply.model
            }
        assertEquals(listOf("quick", "quick", "quick"), models)
        assertEquals(listOf("smart", "quick", "smart", "quick", "quick"), paths.map { it.substringBefore(':') })
    }

    @Test
    fun `stops waiting on a second model that never answers`() {
        val gemini =
            GeminiModel(
                "test-key",
                listOf("smart", "quick"),
                "http://127.0.0.1:${api.address.port}",
                patience = Duration.ofMillis(400),
                headStart = Duration.ofMillis(100),
                lastPatience = Duration.ofMillis(200),
            )
        val call = """{"functionCall":{"id":"g1","name":"wait","args":{}}}"""
        repeat(2) { answers.add(SILENT to "") }
        answer(call)
        val conversation = gemini.start("Open Maps")
        val first = runBlocking { conversation.step(Observation(emptyList(), "Home")) }
        // Even an overloaded first model is then asked again by itself.
        answers.add(503 to "{}")
        answer(call)
        val second = runBlocking { conversation.step(Observation(listOf(ToolResult("g1", "Waited.")), "Home")) }
        assertEquals(listOf("smart", "smart"), listOf(first.reply.model, second.reply.model))
        assertEquals(listOf("smart", "quick", "smart", "smart", "smart"), paths.map { it.substringBefore(':') })
    }

    @Test
    fun `goes back to a resting first model when the second is used up`() {
        val gemini = model("smart", "quick")
        val call = """{"functionCall":{"name":"wait","args":{}}}"""
        answers.add(503 to "{}")
        answer(call)
        runBlocking { gemini.start("Open Maps").step(Observation(emptyList(), "Home")) }
        answers.add(429 to """{"error":{"details":[{"violations":[{"quotaId":"RequestsPerDay"}]}]}}""")
        answer(call)
        val reply = runBlocking { gemini.start("Next").step(Observation(emptyList(), "Home")) }.reply
        assertEquals("smart", reply.model)
        assertEquals(listOf("smart", "quick", "quick", "smart"), paths.map { it.substringBefore(':') })
    }

    @Test
    fun `asks the last model again when a request hangs`() {
        val gemini =
            GeminiModel(
                "test-key",
                listOf("only"),
                "http://127.0.0.1:${api.address.port}",
                lastPatience = Duration.ofMillis(300),
            )
        answers.add(SILENT to "")
        answer("""{"functionCall":{"name":"wait","args":{}}}""")
        val reply = runBlocking { gemini.start("Open Maps").step(Observation(emptyList(), "Home")) }.reply
        assertEquals("wait", reply.calls.single().name)
        assertEquals(2, paths.size)
    }

    @Test
    fun `starts with the quick model at its lowest thinking level`() {
        assertEquals("gemini-3.5-flash-lite", GeminiModel.DEFAULT_MODELS.first())
        for ((name, level) in listOf("some-flash-lite" to "MINIMAL", "some-flash" to "LOW")) {
            answer("""{"functionCall":{"name":"wait","args":{}}}""")
            runBlocking { model(name).start("Open Maps").step(Observation(emptyList(), "Home")) }
            val sent = requests.last().at("generationConfig", "thinkingConfig", "thinkingLevel")
            assertEquals(level, sent.jsonPrimitive.content)
        }
    }

    @Test
    fun `asks for a tool after an answer in words, without starting over`() {
        answer("""{"text":"I will look."}""")
        answer("""{"functionCall":{"name":"wait","args":{}}}""")
        step("one")
        step("two")
        val last = requests[1].at("contents", 2, "parts", 0, "text").jsonPrimitive.content
        assertTrue(last, last.startsWith(Prompt.NUDGE) && last.endsWith("two"))
    }

    @Test
    fun `checks every model at the start`() {
        answer("""{"text":"OK"}""")
        answers.add(400 to """{"error":{"details":[{"reason":"API_KEY_INVALID"}]}}""")
        val lines = runBlocking { model("smart", "quick").check() }
        assertTrue(lines[0], lines[0].startsWith("smart works."))
        assertTrue(lines[1], "key isn't valid" in lines[1])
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

    private companion object {
        /** The stand-in never answers. */
        const val SILENT = 0
    }
}
