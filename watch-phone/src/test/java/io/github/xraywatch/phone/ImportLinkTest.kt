package io.github.xraywatch.phone

import io.github.xraywatch.transfer.ImportTransfer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ImportLinkTest {
    @Test
    fun `accepts an HTTPS subscription or VLESS link and trims surrounding whitespace`() {
        assertEquals("https://example.test/AbC", "  https://example.test/AbC\n".toImportLink())
        assertEquals("VLESS://test@example.test", "VLESS://test@example.test".toImportLink())
    }

    @Test
    fun `rejects unsupported content and multiple links`() {
        assertNull("".toImportLink())
        assertNull("http://example.test/subscription".toImportLink())
        assertNull("WIFI:T:WPA;S:example;;".toImportLink())
        assertNull("https://example.test/first\nvless://next@example.test".toImportLink())
    }

    @Test
    fun `enforces the transfer limit in UTF-8 bytes`() {
        val prefix = "https://example.test/"
        val limit = ImportTransfer.MAX_BYTES - prefix.length
        val maximum = prefix + "x".repeat(limit)
        assertEquals(maximum, maximum.toImportLink())
        assertNull((maximum + "x").toImportLink())
        assertNull((prefix + "я".repeat(limit)).toImportLink())
    }
}
