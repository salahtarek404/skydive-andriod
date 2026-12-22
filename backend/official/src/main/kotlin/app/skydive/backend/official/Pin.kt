package app.skydive.backend.official

import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Trusts one certificate and nothing else. The home server signs its own certificate, so the usual
 * authorities can't vouch for it. The fingerprint from the pairing link does.
 */
internal class Pin private constructor(
    private val fingerprint: ByteArray,
) : X509TrustManager {
    override fun checkServerTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
    ) {
        val sent = chain?.firstOrNull() ?: throw CertificateException("No certificate.")
        val actual = MessageDigest.getInstance("SHA-256").digest(sent.encoded)
        if (!MessageDigest.isEqual(actual, fingerprint)) throw CertificateException("Not the paired server.")
    }

    override fun checkClientTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
    ): Unit = throw CertificateException("Not a server.")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        fun apply(
            builder: OkHttpClient.Builder,
            certificate: String,
        ) {
            val pin = Pin(Base64.getUrlDecoder().decode(certificate))
            val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(pin), null) }
            builder.sslSocketFactory(context.socketFactory, pin)
            // The exact certificate is already proven, and a home address can change.
            builder.hostnameVerifier { _, _ -> true }
        }
    }
}
