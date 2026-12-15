package io.github.xraywatch.app

import io.github.xraywatch.transfer.readTextBounded
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal class SubscriptionClient(
    private val calls: Call.Factory = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build(),
) {
    fun download(url: String): List<ProfileNode> {
        val request = Request.Builder()
            .url(requireNotNull(url.toHttpUrlOrNull()?.takeIf {
                it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.fragment == null
            }))
            .header("User-Agent", "XrayWatchRust/0.2.0")
            .header("Accept", "text/plain, application/octet-stream")
            .build()

        return try {
            readResponse(request)
        } catch (_: IOException) {
            throw SubscriptionDownloadFailure()
        }
    }

    private fun readResponse(request: Request): List<ProfileNode> =
        calls.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Subscription request failed")
            val body = response.body
            val mediaType = body.contentType()
            if (mediaType != null && "${mediaType.type}/${mediaType.subtype}" !in TEXT_TYPES) {
                throw UnsupportedSubscription()
            }
            if (body.contentLength() > MAX_RESPONSE) throw UnsupportedSubscription()
            val text = try {
                body.byteStream().use { it.readTextBounded(MAX_RESPONSE) }
            } catch (_: IllegalArgumentException) {
                throw UnsupportedSubscription()
            }
            parseSubscription(text)
        }

    companion object {
        private const val MAX_RESPONSE = 512 * 1024
        private val TEXT_TYPES = setOf("text/plain", "application/octet-stream")

        fun parseSubscription(body: String): List<ProfileNode> {
            val lines = if (body.lineSequence().any { it.trim().startsWith("vless://", ignoreCase = true) }) {
                body.lineSequence()
            } else {
                val encoded = body.filterNot(Char::isWhitespace)
                try {
                    Base64.getDecoder().decode(encoded)
                } catch (_: IllegalArgumentException) {
                    try {
                        Base64.getUrlDecoder().decode(encoded)
                    } catch (_: IllegalArgumentException) {
                        throw UnsupportedSubscription()
                    }
                }.toString(Charsets.UTF_8).removePrefix("\uFEFF").lineSequence()
            }

            val nodes = linkedMapOf<String, ProfileNode>()
            for (line in lines) {
                val link = line.trim()
                if (!link.startsWith("vless://", ignoreCase = true)) continue
                val node = try {
                    ProfileNode(link)
                } catch (_: IllegalArgumentException) {
                    continue
                }
                nodes.putIfAbsent(node.id, node)
            }
            if (nodes.isEmpty()) throw UnsupportedSubscription()
            return nodes.values.toList()
        }
    }
}

internal class UnsupportedSubscription : IllegalArgumentException()
internal class SubscriptionDownloadFailure : IOException()
