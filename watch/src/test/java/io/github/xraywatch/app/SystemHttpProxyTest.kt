package io.github.xraywatch.app

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SystemHttpProxyTest {
    private val defaults = SystemHttpProxy.KEYS.associateWith<String, String?> { null } +
        mapOf(SystemHttpProxy.HOST to "", SystemHttpProxy.PORT to "0")

    private class Journal : ProxyJournal {
        var before: Map<String, String?>? = null
        override fun read() = before
        override fun save(values: Map<String, String?>) { before = values }
        override fun clear() { before = null }
    }

    private class Device(
        initial: Map<String, String?>,
        private val journal: Journal,
    ) : AndroidProxySettings {
        val values = initial.toMutableMap()
        var writable = true
        var applyVisible = true
        var clearVisible = true
        var effective: Pair<String, Int>? = null
        var writes = 0

        override fun read(key: String) = values[key]
        override fun write(key: String, value: String?) {
            check(writable)
            assertNotNull(journal.before)
            writes++
            values[key] = value
            if (key == SystemHttpProxy.HTTP_PROXY) {
                when (value) {
                    SystemHttpProxy.LOCAL_VALUE -> if (applyVisible) {
                        values[SystemHttpProxy.HOST] = "127.0.0.1"
                        values[SystemHttpProxy.PORT] = "10909"
                        values[SystemHttpProxy.EXCLUSIONS] = ""
                        values[SystemHttpProxy.PAC] = ""
                        effective = SystemHttpProxy.LOCAL_ADDRESS
                    }
                    ":0" -> if (clearVisible) {
                        values[SystemHttpProxy.HOST] = ""
                        values[SystemHttpProxy.PORT] = "0"
                        effective = null
                    }
                }
            }
        }

        override fun canWrite() = writable
        override fun effectiveProxy() = effective
    }

    @Test
    fun `backs up before applying and restores exact settings after restart`() = runBlocking {
        val journal = Journal()
        val device = Device(defaults, journal)
        assertEquals(SystemProxyStatus.ACTIVE, SystemHttpProxy(device, journal) {}.apply())
        assertEquals(defaults, journal.before)
        assertEquals(SystemHttpProxy.LOCAL_ADDRESS, device.effective)
        assertEquals(SystemProxyStatus.OFF, SystemHttpProxy(device, journal) {}.restore())
        assertEquals(defaults, device.values)
        assertNull(journal.before)
    }

    @Test
    fun `permission denial and pre-existing proxies write nothing`() = runBlocking {
        val journal = Journal()
        val device = Device(defaults, journal)
        val session = SystemHttpProxy(device, journal) {}
        device.writable = false
        assertEquals(SystemProxyStatus.PERMISSION_REQUIRED, session.apply())
        device.writable = true
        device.values[SystemHttpProxy.HTTP_PROXY] = "null"
        assertEquals(SystemProxyStatus.EXISTING_PROXY, session.apply())
        device.values[SystemHttpProxy.HTTP_PROXY] = null
        device.effective = "gateway.example" to 8080
        assertEquals(SystemProxyStatus.EXISTING_PROXY, session.apply())
        assertEquals(0, device.writes)
        assertNull(journal.before)
    }

    @Test
    fun `failed effective readback restores raw settings`() = runBlocking {
        val journal = Journal()
        val device = Device(defaults, journal)
        device.applyVisible = false
        assertEquals(SystemProxyStatus.FAILED, SystemHttpProxy(device, journal) {}.apply())
        assertEquals(defaults, device.values)
        assertNull(journal.before)
    }

    @Test
    fun `another proxy is left alone and its original backup survives`() = runBlocking {
        val journal = Journal()
        val device = Device(defaults, journal)
        val session = SystemHttpProxy(device, journal) {}
        assertEquals(SystemProxyStatus.ACTIVE, session.apply())
        device.values[SystemHttpProxy.HTTP_PROXY] = "gateway.example:8080"
        device.effective = "gateway.example" to 8080
        assertEquals(SystemProxyStatus.RESTORE_REQUIRED, session.restore())
        assertEquals("gateway.example:8080", device.values[SystemHttpProxy.HTTP_PROXY])
        assertEquals(defaults, journal.before)
        assertEquals(1, device.writes)
    }

    @Test
    fun `lost permission defers recovery until the next successful attempt`() = runBlocking {
        val journal = Journal()
        val device = Device(defaults, journal)
        val session = SystemHttpProxy(device, journal) {}
        assertEquals(SystemProxyStatus.ACTIVE, session.apply())
        device.writable = false
        assertEquals(SystemProxyStatus.RESTORE_REQUIRED, session.restore())
        assertEquals(defaults, journal.before)
        device.writable = true
        device.clearVisible = false
        assertEquals(SystemProxyStatus.RESTORE_REQUIRED, session.restore())
        assertEquals(defaults, journal.before)
        device.clearVisible = true
        assertEquals(SystemProxyStatus.OFF, session.restore())
        assertEquals(defaults, device.values)
        assertNull(journal.before)
    }
}
