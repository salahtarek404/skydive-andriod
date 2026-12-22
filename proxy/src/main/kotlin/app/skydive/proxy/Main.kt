package app.skydive.proxy

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import io.ktor.server.application.serverConfig
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import java.io.File
import java.io.PrintStream

private const val DEFAULT_PORT = 8787
private const val DEFAULT_DAILY_TOKENS = 1_000_000L

/**
 * Settings come from the environment:
 * ANTHROPIC_API_KEY, SKYDIVE_DATA (folder), PORT, SKYDIVE_DAILY_TOKENS, SKYDIVE_MODEL, and
 * SKYDIVE_BEHIND_TLS=1 for a cloud host that adds HTTPS itself.
 */
fun main() {
    val env = System.getenv()
    val port = env["PORT"]?.toInt() ?: DEFAULT_PORT
    val behindTls = env["SKYDIVE_BEHIND_TLS"] == "1"
    val pairing = Pairing(File(env["SKYDIVE_DATA"] ?: "skydive-data"))
    val model = ClaudeModel(AnthropicOkHttpClient.fromEnv(), env["SKYDIVE_MODEL"] ?: ClaudeModel.DEFAULT_MODEL)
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
