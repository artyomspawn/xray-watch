package io.github.xraywatch.app

import com.google.gson.Gson
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.util.Base64

// URI fields and outbound mapping adapted from v2rayNG's VlessFmt, FmtBase and CoreOutboundBuilder.
internal class VlessProfile private constructor(
    val name: String,
    val address: String,
    val port: Int,
    private val id: String,
    private val parameters: Map<String, String>,
) {
    fun coreConfig(): String {
        val reality = mutableMapOf(
            "serverName" to parameters.getValue("sni"),
            "fingerprint" to parameters.getValue("fp"),
            "publicKey" to parameters.getValue("pbk"),
            "shortId" to parameters["sid"].orEmpty(),
        )
        parameters["spx"]?.let { reality["spiderX"] = it }
        parameters["pqv"]?.let { reality["mldsa65Verify"] = it }
        return gson.toJson(
            mapOf(
                "log" to mapOf("loglevel" to "none"),
                "inbounds" to listOf(
                    mapOf("listen" to LOOPBACK, "port" to HTTP_PORT, "protocol" to "http"),
                    mapOf("listen" to LOOPBACK, "port" to SOCKS_PORT, "protocol" to "socks"),
                ),
                "outbounds" to listOf(
                    mapOf(
                        "tag" to "watch",
                        "protocol" to "vless",
                        "settings" to mapOf(
                            "address" to address, "port" to port, "id" to id,
                            "encryption" to "none", "flow" to parameters["flow"].orEmpty(),
                        ),
                        "streamSettings" to mapOf(
                            "network" to "raw", "security" to "reality", "realitySettings" to reality,
                        ),
                    ),
                ),
            ),
        )
    }

    companion object {
        const val LOOPBACK = "127.0.0.1"
        const val HTTP_PORT = 10909
        const val SOCKS_PORT = 10908
        const val MAX_LINK_LENGTH = 16_384

        private val gson = Gson()
        private val uuid = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", RegexOption.IGNORE_CASE)
        private val shortId = Regex("([0-9a-fA-F]{2}){0,8}")
        private val key = Regex("[A-Za-z0-9_-]{43}")
        private val supportedKeys = setOf(
            "type", "security", "encryption", "headerType", "flow", "sni", "fp", "pbk", "sid", "spx", "pqv",
        )

        fun parse(input: String): VlessProfile {
            require(input.length <= MAX_LINK_LENGTH)
            val uri = try {
                URI(input.trim())
            } catch (_: URISyntaxException) {
                throw IllegalArgumentException("Invalid URI")
            }
            require(uri.scheme.equals("vless", ignoreCase = true) && uri.rawPath.orEmpty().isEmpty())
            val host = requireNotNull(uri.host).removeSurrounding("[", "]")
            require(uri.port in 1..65535)
            val id = requireNotNull(uri.userInfo)
            require(uuid.matches(id))

            val parameters = mutableMapOf<String, String>()
            for (pair in requireNotNull(uri.rawQuery).split('&')) {
                val parts = pair.split('=', limit = 2)
                require(parts.size == 2 && parts[0] in supportedKeys)
                require(parameters.put(parts[0], decode(parts[1])) == null)
            }
            require(parameters["security"] == "reality")
            require(parameters["type"] in listOf(null, "tcp", "raw"))
            require(parameters["encryption"] in listOf(null, "none"))
            require(parameters["headerType"] in listOf(null, "none"))
            require(parameters["flow"] in listOf(null, "", "xtls-rprx-vision"))
            require(!parameters["sni"].isNullOrBlank() && !parameters["fp"].isNullOrBlank())
            val publicKey = requireNotNull(parameters["pbk"])
            require(key.matches(publicKey) && Base64.getUrlDecoder().decode(publicKey).size == 32)
            require(shortId.matches(parameters["sid"].orEmpty()))

            val name = uri.rawFragment?.let(::decode)?.filterNot(Char::isISOControl)?.trim().orEmpty()
            return VlessProfile(name.take(96).ifBlank { host }, host, uri.port, id, parameters)
        }

        private fun decode(value: String): String =
            URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
    }
}
