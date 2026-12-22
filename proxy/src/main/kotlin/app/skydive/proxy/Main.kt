package app.skydive.proxy

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import io.ktor.server.application.serverConfig
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.PrintStream

private const val DEFAULT_PORT = 8787
private const val DEFAULT_DAILY_TOKENS = 1_000_000L

/**
 * Settings come from the environment:
 * GEMINI_API_KEY or a Claude key in ANTHROPIC_API_KEY, SKYDIVE_DATA (folder), PORT, SKYDIVE_API_URL and
 * SKYDIVE_API_KEY for another service, which also needs SKYDIVE_MODEL, SKYDIVE_DAILY_TOKENS, SKYDIVE_MODEL, and
 * SKYDIVE_BEHIND_TLS=1 for a cloud host that adds HTTPS itself.
 */
fun main() {
    val env = System.getenv()
    val port = env["PORT"]?.toInt() ?: DEFAULT_PORT
    val behindTls = env["SKYDIVE_BEHIND_TLS"] == "1"
    val pairing = Pairing(File(env["SKYDIVE_DATA"] ?: "skydive-data"))
    val model = model(env)
    val sessions = Sessions(model, env["SKYDIVE_DAILY_TOKENS"]?.toLong() ?: DEFAULT_DAILY_TOKENS)

    if (!behindTls) show(pairing, port)
    embeddedServer(
        Netty,
        serverConfig(applicationEnvironment()) { module { skydive(sessions, pairing.code) } },
    ) {
        if (behindTls) {
            connector { this.port = port }
        } else {
            sslConnector(
                pairing.keyStore,
                Pairing.ALIAS,
                { pairing.password },
                { pairing.password },
            ) { this.port = port }
        }
    }.start(wait = true)
}

/** Another service comes first when its address is set. Then Gemini, if its key is the only one. Claude can also use a sign-in instead of a key. */
private fun model(env: Map<String, String>): Model {
    val address = env["SKYDIVE_API_URL"]
    if (!address.isNullOrBlank()) return otherModel(address, env)
    val gemini = env["GEMINI_API_KEY"]
    if (gemini.isNullOrBlank() || !env["ANTHROPIC_API_KEY"].isNullOrBlank()) {
        println("Using Claude.")
        return ClaudeModel(AnthropicOkHttpClient.fromEnv(), env["SKYDIVE_MODEL"] ?: ClaudeModel.DEFAULT_MODEL)
    }
    println("Using Gemini. On its free tier, Google may use what you send to improve its products, and people may")
    println("read it. That includes the words on your phone's screen, so don't use it with private apps.")
    val model = GeminiModel(gemini.trim(), env["SKYDIVE_MODEL"]?.let(::listOf) ?: GeminiModel.DEFAULT_MODELS)
    println("Checking the key...")
    runBlocking { model.check() }.forEach(::println)
    return model
}

/** Any service that speaks OpenAI's chat completions. */
private fun otherModel(
    address: String,
    env: Map<String, String>,
): Model {
    val name = requireNotNull(env["SKYDIVE_MODEL"]?.takeIf { it.isNotBlank() }) { "Set SKYDIVE_MODEL too." }
    val model = OpenAiModel(address, env["SKYDIVE_API_KEY"].orEmpty().trim(), name.trim())
    println("Using $name at $address. The words on your phone's screen are sent there, so read how that")
    println("service treats them before using it with anything private.")
    println("Checking the key...")
    runBlocking { println(model.check()) }
    return model
}

private fun show(
    pairing: Pairing,
    port: Int,
) {
    // Windows consoles don't use UTF-8 by default, and the QR code needs it.
    val out = PrintStream(System.out, true, Charsets.UTF_8)
    val addresses = Pairing.addresses()
    if (addresses.isEmpty()) out.println("This computer isn't on a home network, so a phone can't reach it.")
    for (address in addresses) {
        val link = pairing.link(address, port)
        out.println("\nScan this with your phone's camera to pair Skydive with $address:\n")
        out.println(Pairing.qr(link))
        out.println(
            "\nOr paste this link into Skydive. Keep it private, because it gives access to your server:\n$link",
        )
    }
}
