package app.skydive.backend.official

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.util.Base64

/**
 * What the server's pairing link holds. [certificate] is the SHA-256 of the home server's own
 * certificate. It is null for a hosted server, which has a normal one.
 */
data class ServerLink(
    val url: String,
    val code: String,
    val certificate: String?,
) {
    val host: String get() = URI(url).host

    /** Keeps the code out of logs and crash reports. */
    override fun toString() = "ServerLink($url)"

    companion object {
        private const val SHA256_BYTES = 32
        private const val PREFIX = "skydive://pair?"

        /** Null unless this is a complete link to an encrypted server. */
        fun parse(link: String): ServerLink? {
            val text = link.trim()
            if (!text.startsWith(PREFIX)) return null
            return try {
                val fields =
                    text.removePrefix(PREFIX).split("&").associate {
                        it.substringBefore("=") to URLDecoder.decode(it.substringAfter("=", ""), "UTF-8")
                    }
                val url = URI(fields["url"].orEmpty())
                val code = fields["code"].orEmpty()
                val plain =
                    url.userInfo == null &&
                        url.path
                            .orEmpty()
                            .trim('/')
                            .isEmpty() &&
                        url.query == null
                if (url.scheme != "https" || url.host.isNullOrEmpty() || !plain || !usable(code)) return null
                val certificate = fields["cert"]
                if (certificate != null && Base64.getUrlDecoder().decode(certificate).size != SHA256_BYTES) return null
                ServerLink(url.toString().trimEnd('/'), code, certificate)
            } catch (_: URISyntaxException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun usable(code: String) =
            code.isNotEmpty() && code.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_" }
    }
}
