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
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import go.Seq
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal enum class ProxyStatus(val label: Int) {
    OFF(R.string.status_off),
    STARTING(R.string.status_starting),
    READY(R.string.status_ready),
    STOPPING(R.string.status_stopping),
    CORE_ERROR(R.string.error_core),
    CHECK_ERROR(R.string.error_check),
}

internal data class ProxyState(
    val status: ProxyStatus = ProxyStatus.OFF,
    val delayMs: Long? = null,
) {
    val active: Boolean
        get() = when (status) {
            ProxyStatus.STARTING, ProxyStatus.READY, ProxyStatus.STOPPING -> true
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
                    mutableState.value = ProxyState(ProxyStatus.CORE_ERROR)
                    stopSelf()
                    return START_NOT_STICKY
                }
                mutableState.value = ProxyState(ProxyStatus.STARTING)
                session = scope.launch { runSession() }
            }
            ACTION_STOP -> {
                if (session?.isActive == true) {
                    mutableState.value = ProxyState(ProxyStatus.STOPPING)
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
        if (session?.isActive == true) mutableState.value = ProxyState(ProxyStatus.STOPPING)
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runSession() {
        var controller: CoreController? = null
        var result = ProxyStatus.OFF
        var phase = ProxyStatus.CORE_ERROR
        try {
            withContext(Dispatchers.IO) {
                val profile = requireNotNull(ProfileFile(this@CoreProxyOnlyService).read())
                Seq.setContext(applicationContext)
                Libv2ray.initCoreEnv(filesDir.absolutePath, "")
                val core = Libv2ray.newCoreController(CoreEvents)
                controller = core
                core.startLoop(profile.coreConfig(), 0)
                check(core.isRunning)
            }
            phase = ProxyStatus.CHECK_ERROR
            val elapsed = withContext(Dispatchers.IO) { checkHttps() }
            if (Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) {
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification(ProxyStatus.READY))
            }
            mutableState.value = ProxyState(ProxyStatus.READY, elapsed)
            awaitCancellation()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            reportFailure(phase.name, error)
            result = phase
        } catch (error: LinkageError) {
            reportFailure("jni", error)
            result = ProxyStatus.CORE_ERROR
        } finally {
            mutableState.value = ProxyState(ProxyStatus.STOPPING)
            withContext(NonCancellable) {
                try {
                    withContext(Dispatchers.IO) { controller?.stopLoop() }
                } catch (error: Exception) {
                    reportFailure("stop", error)
                    result = ProxyStatus.CORE_ERROR
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                mutableState.value = ProxyState(result)
            }
        }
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

    private fun checkHttps(): Long {
        val client = OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(VlessProfile.LOOPBACK, VlessProfile.HTTP_PORT)))
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
        val start = SystemClock.elapsedRealtime()
        try {
            client.newCall(Request.Builder().url(PROBE_URL).build()).execute().use {
                check(it.code == 204)
            }
            return SystemClock.elapsedRealtime() - start
        } finally {
            client.connectionPool.evictAll()
        }
    }

    private fun reportFailure(phase: String, error: Throwable) {
        // Native exceptions and network errors can contain the endpoint or configuration.
        Log.w("XrayWatch", "Proxy only / $phase: ${error.javaClass.simpleName}")
    }

    private object CoreEvents : CoreCallbackHandler {
        override fun startup() = 0L
        override fun shutdown() = 0L
        override fun onEmitStatus(code: Long, status: String?) = 0L
    }

    companion object {
        internal const val ACTION_START = "io.github.xraywatch.app.START"
        internal const val ACTION_STOP = "io.github.xraywatch.app.STOP"
        private const val CHANNEL_ID = "proxy"
        private const val NOTIFICATION_ID = 1
        private const val PROBE_URL = "https://www.gstatic.com/generate_204"

        private val mutableState = MutableStateFlow(ProxyState())
        internal val state = mutableState.asStateFlow()

        internal fun command(context: Context, action: String) {
            val intent = Intent(context, CoreProxyOnlyService::class.java).setAction(action)
            if (action == ACTION_START) context.startForegroundService(intent)
            else context.startService(intent)
        }
    }
}
