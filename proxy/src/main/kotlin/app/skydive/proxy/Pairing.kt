package app.skydive.proxy

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import io.ktor.network.tls.certificates.buildKeyStore
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The server's own certificate and pairing code, made once and kept in [folder]. The phone gets the
 * certificate's fingerprint from the pairing link, so nobody else on the Wi-Fi can pose as the server.
 */
class Pairing(
    folder: File,
) {
    private val codeFile = File(folder, "pairing-code.txt")
    private val storeFile = File(folder, "certificate.p12")

    val code: String
    val password: CharArray
    val keyStore: KeyStore

    init {
        check(folder.isDirectory || folder.mkdirs()) { "Can't create ${folder.absolutePath}." }
        if (!codeFile.exists()) codeFile.writeText(secret())
        code = codeFile.readText().trim()
        // The two files sit side by side, so a separate password would add nothing.
        password = code.toCharArray()
        keyStore = if (storeFile.exists()) load() else create()
    }

    val fingerprint: String
        get() = encode(MessageDigest.getInstance("SHA-256").digest(keyStore.getCertificate(ALIAS).encoded))

    fun link(
        host: String,
        port: Int,
    ): String {
        val fields = listOf("url" to "https://$host:$port", "code" to code, "cert" to fingerprint)
        return fields.joinToString(
            "&",
            "skydive://pair?",
        ) { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
    }

    private fun load(): KeyStore =
        KeyStore.getInstance("PKCS12").apply { storeFile.inputStream().use { load(it, password) } }

    private fun create(): KeyStore {
        val made =
            buildKeyStore {
                certificate(ALIAS) {
                    password = String(this@Pairing.password)
                    daysValid = VALID_DAYS
                    keySizeInBits = KEY_BITS
                    domains = listOf("skydive.local")
                }
            }
        val store = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        store.setKeyEntry(ALIAS, made.getKey(ALIAS, password), password, made.getCertificateChain(ALIAS))
        storeFile.outputStream().use { store.store(it, password) }
        return store
    }

    companion object {
        const val ALIAS = "skydive"
        private const val VALID_DAYS = 3650L
        private const val KEY_BITS = 2048
        private const val SECRET_BYTES = 24

        private fun secret() = encode(ByteArray(SECRET_BYTES).also(SecureRandom()::nextBytes))

        private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        /** This computer's addresses on home networks. Virtual adapters can add wrong ones to the list. */
        fun addresses(): List<String> =
            NetworkInterface
                .networkInterfaces()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { it.inetAddresses() }
                .filter { it is Inet4Address && it.isSiteLocalAddress }
                .map { it.hostAddress }
                .toList()

        /** A QR code out of block characters, two rows to a line, dark on light. */
        fun qr(text: String): String {
            val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
            return (0 until code.height step 2).joinToString("\n") { y ->
                (0 until code.width).joinToString("") { x ->
                    val top = code[x, y]
                    val bottom = y + 1 < code.height && code[x, y + 1]
                    when {
                        top && bottom -> " "
                        top -> "▄"
                        bottom -> "▀"
                        else -> "█"
                    }
                }
            }
        }
    }
}
