package io.github.xraywatch.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal enum class SystemProxyStatus {
    OFF, ACTIVE, PERMISSION_REQUIRED, EXISTING_PROXY, FAILED, RESTORE_REQUIRED
}

internal interface AndroidProxySettings {
    fun read(key: String): String?
    fun write(key: String, value: String?)
    fun canWrite(): Boolean
    fun effectiveProxy(): Pair<String, Int>?
}

internal interface ProxyJournal {
    fun read(): Map<String, String?>?
    fun save(values: Map<String, String?>)
    fun clear()
}

internal class SystemHttpProxy(
    private val settings: AndroidProxySettings,
    private val journal: ProxyJournal,
    private val waitForObserver: suspend () -> Unit = { delay(250) },
) {
    suspend fun apply(): SystemProxyStatus {
        if (!settings.canWrite()) return SystemProxyStatus.PERMISSION_REQUIRED
        return try {
            if (journal.read() != null) return SystemProxyStatus.RESTORE_REQUIRED
            val original = snapshot()
            if (!isDefault(original) || settings.effectiveProxy() != null) {
                return SystemProxyStatus.EXISTING_PROXY
            }
            journal.save(original)
            if (snapshot() != original || settings.effectiveProxy() != null) {
                journal.clear()
                return SystemProxyStatus.EXISTING_PROXY
            }
            settings.write(HTTP_PROXY, LOCAL_VALUE)
            if (waitUntil { settings.effectiveProxy() == LOCAL_ADDRESS }) {
                SystemProxyStatus.ACTIVE
            } else {
                rollbackFailure()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            rollbackFailure()
        }
    }

    suspend fun restore(): SystemProxyStatus = try {
        restoreSnapshot()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        SystemProxyStatus.RESTORE_REQUIRED
    }

    suspend fun rollbackFailure(): SystemProxyStatus =
        if (restore() == SystemProxyStatus.OFF) SystemProxyStatus.FAILED else SystemProxyStatus.RESTORE_REQUIRED

    private suspend fun restoreSnapshot(): SystemProxyStatus {
        val original = journal.read() ?: return SystemProxyStatus.OFF
        if (!isDefault(original)) return SystemProxyStatus.RESTORE_REQUIRED
        val current = snapshot()
        val effective = settings.effectiveProxy()
        if (current == original && effective != LOCAL_ADDRESS) {
            journal.clear()
            return SystemProxyStatus.OFF
        }
        if (!settings.canWrite() || foreignChanges(current, original) ||
            (effective != null && effective != LOCAL_ADDRESS)
        ) {
            return SystemProxyStatus.RESTORE_REQUIRED
        }

        // An empty host and port zero clears ConnectivityService's cached proxy.
        settings.write(HTTP_PROXY, CLEAR_VALUE)
        if (!waitUntil { settings.effectiveProxy() != LOCAL_ADDRESS }) {
            return SystemProxyStatus.RESTORE_REQUIRED
        }
        if (foreignChanges(snapshot(), original)) return SystemProxyStatus.RESTORE_REQUIRED
        for (key in KEYS) {
            if (settings.read(key) != original[key]) settings.write(key, original[key])
        }
        if (snapshot() != original) return SystemProxyStatus.RESTORE_REQUIRED
        journal.clear()
        return SystemProxyStatus.OFF
    }

    private fun snapshot() = KEYS.associateWith(settings::read)

    private fun isDefault(values: Map<String, String?>): Boolean =
        values.keys == KEYS.toSet() && values.all { (key, value) ->
            value == null || value.isEmpty() || (key == HTTP_PROXY && value == CLEAR_VALUE) ||
                (key == PORT && value == "0")
        }

    private fun foreignChanges(current: Map<String, String?>, original: Map<String, String?>): Boolean =
        current.any { (key, value) ->
            value != original[key] && value != APPLIED_VALUES[key] && value != CLEARED_VALUES[key]
        }

    private suspend fun waitUntil(condition: () -> Boolean): Boolean {
        repeat(20) {
            if (condition()) return true
            waitForObserver()
        }
        return condition()
    }

    companion object {
        const val HTTP_PROXY = "http_proxy"
        const val HOST = "global_http_proxy_host"
        const val PORT = "global_http_proxy_port"
        const val EXCLUSIONS = "global_http_proxy_exclusion_list"
        const val PAC = "global_proxy_pac_url"
        val KEYS = listOf(HTTP_PROXY, HOST, PORT, EXCLUSIONS, PAC)

        val LOCAL_ADDRESS = VlessProfile.LOOPBACK to VlessProfile.HTTP_PORT
        val LOCAL_VALUE = "${VlessProfile.LOOPBACK}:${VlessProfile.HTTP_PORT}"
        private const val CLEAR_VALUE = ":0"
        private val APPLIED_VALUES = mapOf(
            HTTP_PROXY to LOCAL_VALUE,
            HOST to VlessProfile.LOOPBACK,
            PORT to VlessProfile.HTTP_PORT.toString(),
            EXCLUSIONS to "",
            PAC to "",
        )
        private val CLEARED_VALUES = APPLIED_VALUES + mapOf(HTTP_PROXY to CLEAR_VALUE, HOST to "", PORT to "0")
    }
}
