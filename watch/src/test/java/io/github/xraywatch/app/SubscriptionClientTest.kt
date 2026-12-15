package io.github.xraywatch.app

import java.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SubscriptionClientTest {
    private val url = "https://example.test/fixture"
    private val prefix = "vless://11111111-2222-4333-8444-555555555555@"
    private val query = "?type=tcp&security=reality&sni=front.example.test&fp=chrome" +
        "&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=1234"
    private val first = "${prefix}one.example.test:443$query#First"
    private val second = "${prefix}two.example.test:443$query#Second"

    @Test
    fun `imports plain and base64 with one entry per compatible server`() {
        val listing = "$first\nvmess://ignored\n$first\n$second\n"
        val encoded = Base64.getEncoder().encodeToString(listing.toByteArray()).chunked(40).joinToString("\n")
        for (text in listOf(listing, encoded)) {
            assertEquals(listOf("First", "Second"), SubscriptionClient.parseSubscription(text).map { it.profile.name })
        }
    }

    @Test
    fun `retains a selected server through a refresh by connection id`() {
        val profiles = Profiles().replaceSubscription(url, SubscriptionClient.parseSubscription("$first\n$second"))
        assertNull(profiles.selected)
        val selected = profiles.select(profiles.nodes.first().id)
        val newNodes = SubscriptionClient.parseSubscription("$second\n${first.replace("#First", "#Renamed")}")
        assertEquals("Renamed", selected.replaceSubscription(url, newNodes).selected?.profile?.name)
        assertNull(selected.replaceSubscription(url, SubscriptionClient.parseSubscription(second)).selected)
    }

    @Test
    fun `fetches over https and rejects html and http failures`() {
        fun client(code: Int, media: String) = SubscriptionClient(OkHttpClient.Builder()
            .addInterceptor { chain ->
                assertEquals(url, chain.request().url.toString())
                assertEquals("XrayWatchRust/0.2.0", chain.request().header("User-Agent"))
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("Fixture").body(first.toResponseBody(media.toMediaType())).build()
            }.build())

        assertEquals("First", client(200, "text/plain; charset=utf-8").download(url).single().profile.name)
        assertThrows<UnsupportedSubscription> { client(200, "text/html").download(url) }
        assertThrows<SubscriptionDownloadFailure> { client(403, "text/plain").download(url) }
        assertThrows<IllegalArgumentException> { client(200, "text/plain").download("http://example.test/fixture") }
    }

    @Test
    fun `requires at least one compatible VLESS Reality node`() {
        for (input in listOf("", "trojan://ignored", first.replace("type=tcp", "type=xhttp"))) {
            assertThrows<UnsupportedSubscription> { SubscriptionClient.parseSubscription(input) }
        }
    }
}
