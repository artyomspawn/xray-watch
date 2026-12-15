package io.github.xraywatch.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.wear.tiles.TileService
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request

internal enum class ProxyStatus(val label: Int) {
    OFF(R.string.status_off),
    STARTING(R.string.status_starting),
    READY(R.string.status_ready),
    RECONNECTING(R.string.reconnecting),
    STOPPING(R.string.status_stopping),
    CORE_ERROR(R.string.error_core),
}

internal data class ProxyState(
    val status: ProxyStatus = ProxyStatus.OFF,
    val delayMs: Long? = null,
    val system: SystemProxyStatus = SystemProxyStatus.OFF,
    val server: String? = null,
    val uptimeSeconds: Long = 0,
    val traffic: Traffic = Traffic(),
) {
    val active: Boolean
        get() = when (status) {
            ProxyStatus.STARTING, ProxyStatus.RECONNECTING, ProxyStatus.READY, ProxyStatus.STOPPING -> true
            else -> false
        }
}

class CoreProxyOnlyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (session?.isActive != true && !mutableState.value.active) {
                try {
                    startForeground(NOTIFICATION_ID, notification(ProxyStatus.STARTING))
                } catch (error: RuntimeException) {
                    reportFailure("foreground", error)
                    publishState(ProxyState(ProxyStatus.CORE_ERROR))
                    stopSelf()
                    return START_NOT_STICKY
                }
                publishState(ProxyState(ProxyStatus.STARTING))
                session = scope.launch { runSession() }
            }
            ACTION_STOP -> {
                if (session?.isActive == true) {
                    publishState(ProxyState(ProxyStatus.STOPPING))
                    session?.cancel()
                } else if (session == null) {
                    stopSelf()
                }
            }
            else -> if (session == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (session?.isActive == true) publishState(ProxyState(ProxyStatus.STOPPING))
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runSession() {
        var result = ProxyStatus.OFF
        val systemProxy = systemHttpProxy(applicationContext)
        var system = SystemProxyStatus.OFF
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val changes = Channel<Unit>(Channel.CONFLATED)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { changes.trySend(Unit) }
            override fun onLost(network: Network) { changes.trySend(Unit) }
        }
        var registered = false
        var engine: RustSession? = null
        try {
            withContext(Dispatchers.IO) {
                system = systemProxy.restore()
                val profiles = ProfileFile(filesDir).read()
                require(profiles.nodes.isNotEmpty())
                val rust = RustSession(profiles)
                engine = rust
                connectivity.registerDefaultNetworkCallback(callback)
                registered = true
                launch {
                    mutableState.subscriptionCount.collect { if (it > 0) changes.trySend(Unit) }
                }
                var started = 0L
                var retryMs = 5_000L
                var lastNetwork: Network? = null
                var failedId: String? = null
                while (isActive) {
                    val network = connectivity.activeNetwork
                    val switched = network != lastNetwork
                    lastNetwork = network
                    if (switched && rust.current != null) {
                        updateStatus(ProxyState(ProxyStatus.RECONNECTING, system = system))
                        if (system == SystemProxyStatus.ACTIVE) system = systemProxy.restore()
                        rust.disconnect()
                        failedId = null
                    }
                    val latency = when {
                        network == null -> null
                        rust.current == null -> rust.connect(failedId) { checkHttps() }
                        else -> try {
                            checkHttps()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            reportFailure("health", error)
                            null
                        }
                    }
                    ensureActive()
                    if (latency == null) {
                        failedId = rust.current?.id
                        if (system == SystemProxyStatus.ACTIVE) system = systemProxy.restore()
                        if (rust.current != null) rust.disconnect()
                        updateStatus(ProxyState(ProxyStatus.RECONNECTING, system = system))
                        if (network == null) {
                            failedId = null
                            changes.receive()
                        } else if (failedId == null || profiles.nodes.size == 1) {
                            withTimeoutOrNull(retryMs) { changes.receive() }
                            retryMs = (retryMs * 2).coerceAtMost(60_000L)
                            failedId = null
                        }
                        continue
                    }
                    failedId = null
                    retryMs = 5_000L
                    if (started == 0L) started = SystemClock.elapsedRealtime()
                    if (switched || system != SystemProxyStatus.ACTIVE) {
                        system = confirmSystemProxy(systemProxy, system)
                    }
                    ensureActive()
                    val ready = ProxyState(ProxyStatus.READY, latency, system, rust.current?.profile?.name,
                        (SystemClock.elapsedRealtime() - started) / 1000, rust.traffic())
                    updateStatus(ready)
                    val expires = SystemClock.elapsedRealtime() + 180_000
                    while (isActive) {
                        val remaining = expires - SystemClock.elapsedRealtime()
                        if (remaining <= 0) break
                        val visible = mutableState.subscriptionCount.value > 0
                        if (visible) {
                            val snapshot = ready.copy(
                                traffic = rust.traffic(),
                                uptimeSeconds = (SystemClock.elapsedRealtime() - started) / 1000,
                            )
                            ensureActive()
                            mutableState.value = snapshot
                        }
                        val event = withTimeoutOrNull(if (visible) minOf(remaining, 3000L) else remaining) {
                            changes.receive()
                        }
                        if (event != null && connectivity.activeNetwork != lastNetwork) break
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            reportFailure("session", error)
            result = ProxyStatus.CORE_ERROR
        } catch (error: LinkageError) {
            reportFailure("jni", error)
            result = ProxyStatus.CORE_ERROR
        } finally {
            publishState(ProxyState(ProxyStatus.STOPPING))
            withContext(NonCancellable) {
                if (registered) {
                    try {
                        connectivity.unregisterNetworkCallback(callback)
                    } catch (error: RuntimeException) {
                        reportFailure("network-callback", error)
                    }
                }
                withContext(Dispatchers.IO) {
                    system = systemProxy.restore()
                    try {
                        engine?.close()
                    } catch (error: Exception) {
                        reportFailure("stop", error)
                        result = ProxyStatus.CORE_ERROR
                    }
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                publishState(ProxyState(result, system = system))
            }
        }
    }

    private suspend fun confirmSystemProxy(proxy: SystemHttpProxy, previous: SystemProxyStatus): SystemProxyStatus {
        if (previous == SystemProxyStatus.RESTORE_REQUIRED) return previous
        val applied = if (previous == SystemProxyStatus.ACTIVE) previous else proxy.apply()
        if (applied != SystemProxyStatus.ACTIVE) return applied
        return try {
            awaitPlatformProxy()
            checkHttps(usePlatformProxy = true)
            SystemProxyStatus.ACTIVE
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            reportFailure("system-proxy-check", error)
            proxy.rollbackFailure()
        }
    }

    private fun updateStatus(next: ProxyState) {
        if (mutableState.value.status != next.status && (Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        ) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(next.status))
        }
        publishState(next)
    }

    private fun notification(status: ProxyStatus): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CoreProxyOnlyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, WatchActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(status.label))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop_proxy), stop).build())
            .build()
    }

    private fun checkHttps(usePlatformProxy: Boolean = false): Long {
        val address = InetSocketAddress(VlessProfile.LOOPBACK, VlessProfile.HTTP_PORT)
        val localProxy = Proxy(Proxy.Type.HTTP, address)
        var usedLocalProxy = false
        val builder = OkHttpClient.Builder()
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
        if (usePlatformProxy) {
            builder.eventListener(object : EventListener() {
                override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
                    usedLocalProxy = isLocalHttpProxy(proxy)
                }
            })
        } else {
            builder.proxy(localProxy)
        }
        val client = builder.build()
        val start = SystemClock.elapsedRealtime()
        try {
            client.newCall(Request.Builder().url(PROBE_URL).build()).execute().use {
                check(it.code == 204 && (!usePlatformProxy || usedLocalProxy))
            }
            return SystemClock.elapsedRealtime() - start
        } finally {
            client.connectionPool.evictAll()
        }
    }

    private suspend fun awaitPlatformProxy() {
        repeat(20) {
            if (ProxySelector.getDefault()?.select(URI(PROBE_URL))?.firstOrNull()?.let(::isLocalHttpProxy) == true) {
                return
            }
            delay(250)
        }
        error("Platform proxy not selected")
    }

    private fun isLocalHttpProxy(proxy: Proxy): Boolean {
        val address = proxy.address() as? InetSocketAddress ?: return false
        return proxy.type() == Proxy.Type.HTTP &&
            address.hostString == VlessProfile.LOOPBACK && address.port == VlessProfile.HTTP_PORT
    }

    private fun reportFailure(phase: String, error: Throwable) {
        // Native exceptions and network errors can contain the endpoint or configuration.
        Log.w("XrayWatch", "Proxy only / $phase: ${error.javaClass.simpleName}")
    }

    private fun publishState(next: ProxyState) {
        val previous = mutableState.value
        mutableState.value = next
        if (previous.status == next.status && previous.server == next.server) return
        try {
            TileService.getUpdater(applicationContext).requestUpdate(ProxyTileService::class.java)
        } catch (error: RuntimeException) {
            reportFailure("tile-update", error)
        }
    }

    companion object {
        internal const val ACTION_START = "io.github.xraywatch.rust.START"
        internal const val ACTION_STOP = "io.github.xraywatch.rust.STOP"
        private const val CHANNEL_ID = "proxy"
        private const val NOTIFICATION_ID = 1
        private const val PROBE_URL = "https://www.gstatic.com/generate_204"

        private val mutableState = MutableStateFlow(ProxyState())
        internal val state = mutableState.asStateFlow()

        internal suspend fun recoverSystemProxy(context: Context) {
            if (mutableState.value.active) return
            val recovered = withContext(Dispatchers.IO) { systemHttpProxy(context).restore() }
            if (!mutableState.value.active) mutableState.value = mutableState.value.copy(system = recovered)
        }

        internal fun command(context: Context, action: String) {
            val intent = Intent(context, CoreProxyOnlyService::class.java).setAction(action)
            if (action == ACTION_START) context.startForegroundService(intent)
            else context.startService(intent)
        }
    }
}
