package io.github.xraywatch.app

import android.os.SystemClock
import android.util.Log
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.xrayrust.mobile.XrayCore

internal data class Traffic(val sent: Long = 0, val received: Long = 0) {
    operator fun plus(other: Traffic) = Traffic(sent + other.sent, received + other.received)
}

internal class RustSession(private val profiles: Profiles) {
    private var core: XrayCore? = null
    private var completed = Traffic()
    var current: ProfileNode? = null
        private set

    fun traffic(): Traffic {
        val accounts = core?.outboundAccountingSnapshot()?.outbounds ?: return completed
        return completed + Traffic(
            accounts.sumOf { it.uplinkBytes + (it.activeUplinkBytes ?: 0) },
            accounts.sumOf { it.downlinkBytes + (it.activeDownlinkBytes ?: 0) },
        )
    }

    fun disconnect() {
        completed = traffic()
        close()
    }

    fun close() {
        val running = core ?: return
        core = null
        current = null
        running.use { it.stop() }
    }

    suspend fun connect(failed: String?, verify: () -> Long): Long? {
        val preferred = profiles.selected?.takeUnless { it.id == failed }
        if (preferred != null) tryServer(preferred, verify)?.let { return it }
        val candidates = profiles.nodes.filter { it.id != failed && it.id != preferred?.id }
        if (candidates.size == 1) return tryServer(candidates.single(), verify)
        val pending = candidates.chunked(4).iterator()
        while (pending.hasNext()) {
            val timings = measureLatency(pending)
            for (node in profiles.ranked(timings, failed)) {
                tryServer(node, verify)?.let { return it }
            }
        }
        return null
    }

    private suspend fun tryServer(node: ProfileNode, verify: () -> Long): Long? {
        currentCoroutineContext().ensureActive()
        if (core != null && current?.id != node.id) disconnect()
        try {
            if (core == null) {
                val next = XrayCore.create(node.profile.coreConfig(), runtimeWorkerThreads = 1)
                core = next
                next.start()
                current = node
            }
            return verify()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("XrayWatchRust", "Connection failed: ${error.javaClass.simpleName}")
            if (current != null) disconnect() else close()
            return null
        }
    }

    // TCP ranks endpoints. Only an HTTPS 204 through the local listener confirms a route.
    private suspend fun measureLatency(pending: Iterator<List<ProfileNode>>): Map<String, Long> {
        val timings = mutableMapOf<String, Long>()
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (pending.hasNext() && SystemClock.elapsedRealtime() < deadline) {
            val batch = pending.next()
            val results = withContext(Dispatchers.IO) {
                batch.map { node ->
                    async {
                        val start = SystemClock.elapsedRealtime()
                        try {
                            Socket(Proxy.NO_PROXY).use {
                                it.connect(InetSocketAddress(node.profile.address, node.profile.port), 1_800)
                            }
                            node.id to (SystemClock.elapsedRealtime() - start)
                        } catch (_: IOException) {
                            null
                        }
                    }
                }.awaitAll()
            }
            timings.putAll(results.filterNotNull())
        }
        return timings
    }
}
