package io.github.xraywatch.app

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class VlessProfileTest {
    private val id = "11111111-2222-4333-8444-555555555555"
    private val key = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    private val uri = "vless://$id@example.test:443?security=reality&type=tcp&encryption=none" +
        "&sni=origin.example.test&fp=chrome&pbk=$key&sid=1234&spx=%2Fa%3Fx%3Da%2Bb%3D&flow=xtls-rprx-vision"

    @Test
    fun `creates only loopback proxy inbounds and one Reality outbound`() {
        val profile = VlessProfile.parse("$uri#Nord%20%2B%20+Test")
        assertEquals("Nord + +Test", profile.name)
        val config = JsonParser.parseString(profile.coreConfig()).asJsonObject
        val inbounds = config.getAsJsonArray("inbounds").map { it.asJsonObject }
        assertEquals(listOf("http", "socks"), inbounds.map { it["protocol"].asString })
        assertEquals(listOf(10909, 10908), inbounds.map { it["port"].asInt })
        assertEquals(listOf("127.0.0.1", "127.0.0.1"), inbounds.map { it["listen"].asString })

        val outbound = config.getAsJsonArray("outbounds").single().asJsonObject
        assertEquals("vless", outbound["protocol"].asString)
        val settings = outbound.getAsJsonObject("settings")
        assertEquals(id, settings["id"].asString)
        assertEquals("xtls-rprx-vision", settings["flow"].asString)
        val stream = outbound.getAsJsonObject("streamSettings")
        assertEquals("raw", stream["network"].asString)
        assertEquals("reality", stream["security"].asString)
        val reality = stream.getAsJsonObject("realitySettings")
        assertEquals("origin.example.test", reality["serverName"].asString)
        assertEquals("chrome", reality["fingerprint"].asString)
        assertEquals(key, reality["publicKey"].asString)
        assertEquals("1234", reality["shortId"].asString)
        assertEquals("/a?x=a+b=", reality["spiderX"].asString)
    }

    @Test
    fun `supports IPv6 and an empty short ID`() {
        val profile = VlessProfile.parse(uri.replace("example.test:443", "[2001:db8::1]:443")
            .replace("type=tcp", "type=raw").replace("sid=1234", "sid="))
        assertEquals("2001:db8::1", profile.name)
    }

    @Test
    fun `rejects unsupported and malformed profiles without leaking secrets`() {
        val rejected = listOf(
            "", uri.replace("vless:", "trojan:"), uri.replace(":443?", ":0?"),
            uri.replace(id, "invalid"), uri.replace("type=tcp", "type=xhttp"),
            uri.replace("security=reality", "security=tls"), uri.replace("fp=chrome", "fp="),
            uri.replace("sid=1234", "sid=a"), uri.replace(key, "shortkey"),
            "$uri&pbk=$key", "$uri&allowInsecure=1", "$uri#%ZZ",
        )
        for (link in rejected) {
            val error = assertThrows<IllegalArgumentException> { VlessProfile.parse(link) }
            assertFalse(error.message.orEmpty().contains(id))
            assertFalse(error.message.orEmpty().contains(key))
        }
    }
}
