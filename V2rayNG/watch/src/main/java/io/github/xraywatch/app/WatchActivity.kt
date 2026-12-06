package io.github.xraywatch.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.wear.remote.interactions.RemoteActivityHelper
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import io.github.xraywatch.transfer.ImportTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WatchActivity : ComponentActivity() {
    private val messages by lazy { Wearable.getMessageClient(this) }
    private val model by lazy { ViewModelProvider(this)[WatchViewModel::class.java] }
    private lateinit var importRpc: MessageClient.RpcService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleTileAction(intent)
        importRpc = MessageClient.RpcService { _, path, data ->
            val reply = TaskCompletionSource<ByteArray>()
            if (path == ImportTransfer.PATH && data.size in 1..ImportTransfer.MAX_BYTES) {
                model.importFromPhone(data.toString(Charsets.UTF_8)) { reply.trySetResult(byteArrayOf(it.toByte())) }
            } else {
                reply.setResult(byteArrayOf(ImportTransfer.INVALID.toByte()))
            }
            reply.task
        }
        messages.addRpcService(importRpc, ImportTransfer.PATH)
        setContent {
            val proxy by model.proxy.collectAsStateWithLifecycle()
            val profile by model.profile.collectAsStateWithLifecycle()
            val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                model.toggle()
            }
            var showNodes by rememberSaveable { mutableStateOf(false) }
            BackHandler(showNodes) { showNodes = false }
            if (showNodes) {
                NodeScreen(profile, proxy.active, select = { model.select(it); showNodes = false })
            } else WatchScreen(
                proxy, profile,
                toggle = {
                    if (!proxy.active && Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        model.toggle()
                    }
                },
                importProfile = model::importPending,
                importPhone = { openImportOnPhone(model) },
                openNodes = { showNodes = true },
                refresh = model::refresh,
                restoreNetwork = model::recoverNetwork,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleTileAction(intent)
    }

    private fun handleTileAction(intent: Intent) {
        val token = intent.getStringExtra(ProxyTileService.EXTRA_TOKEN) ?: return
        if (!intent.hasExtra(ProxyTileService.EXTRA_ENABLE)) return
        val enabled = intent.getBooleanExtra(ProxyTileService.EXTRA_ENABLE, false)
        intent.removeExtra(ProxyTileService.EXTRA_TOKEN)
        intent.removeExtra(ProxyTileService.EXTRA_ENABLE)
        lifecycleScope.launch {
            val trusted = withContext(Dispatchers.IO) { ProxyTileService.acceptsToken(applicationContext, token) }
            if (!trusted) return@launch
            model.profile.first { !it.busy }
            lifecycle.withResumed { model.setProxyEnabled(enabled) }
        }
    }

    override fun onDestroy() {
        messages.removeRpcService(importRpc)
        super.onDestroy()
    }

    private fun openImportOnPhone(model: WatchViewModel) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, ImportTransfer.PHONE_URI.toUri())
                .addCategory(Intent.CATEGORY_BROWSABLE)
            val request = RemoteActivityHelper(this).startRemoteActivity(intent)
            request.addListener({
                if (runCatching { request.get() }.isFailure) model.phoneUnavailable()
            }, ContextCompat.getMainExecutor(this))
        } catch (_: RuntimeException) {
            model.phoneUnavailable()
        }
    }
}

private val palette = ColorScheme(
    background = Color(0xFF0B0E12),
    surfaceContainer = Color(0xFF171D25),
    primary = Color(0xFF79B8FF),
    onPrimary = Color(0xFF0B0E12),
    onBackground = Color(0xFFF2F5F8),
    onSurface = Color(0xFFF2F5F8),
    onSurfaceVariant = Color(0xFFADB7C4),
    error = Color(0xFFFF8888),
)

@Composable
private fun WatchScreen(
    proxy: ProxyState,
    profile: ProfileState,
    toggle: () -> Unit,
    importProfile: () -> Unit,
    importPhone: () -> Unit,
    openNodes: () -> Unit,
    refresh: () -> Unit,
    restoreNetwork: () -> Unit = {},
) {
    val scroll = rememberTransformingLazyColumnState()
    MaterialTheme(colorScheme = palette) {
        AppScaffold(timeText = {}) {
            ScreenScaffold(scrollState = scroll, contentPadding = PaddingValues(27.dp, 30.dp)) { padding ->
                TransformingLazyColumn(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    state = scroll,
                    contentPadding = padding,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Text(
                            stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    if (profile.name != null) {
                        item {
                            val action = if (proxy.active) R.string.stop_proxy else R.string.start_proxy
                            IconButton(
                                onClick = toggle,
                                enabled = !profile.busy && proxy.status != ProxyStatus.STOPPING,
                                modifier = Modifier.size(64.dp),
                            ) {
                                Image(
                                    painterResource(R.drawable.ic_power),
                                    contentDescription = stringResource(action),
                                    modifier = Modifier.size(28.dp),
                                    colorFilter = ColorFilter.tint(androidx.wear.compose.material3.LocalContentColor.current),
                                )
                            }
                        }
                        item {
                            val color = when (proxy.status) {
                                ProxyStatus.READY -> Color(0xFF51D6A0)
                                ProxyStatus.CORE_ERROR, ProxyStatus.CHECK_ERROR -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onBackground
                            }
                            Text(stringResource(proxy.status.label), color = color, textAlign = TextAlign.Center)
                        }
                        item {
                            Text(
                                profile.name,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                        proxy.delayMs?.let { delay ->
                            item { Text(stringResource(R.string.delay, delay)) }
                        }
                    } else {
                        item {
                            Text(
                                stringResource(when {
                                    profile.busy -> R.string.profile_loading
                                    profile.nodes.isNotEmpty() -> R.string.select_node
                                    else -> R.string.no_profile
                                }),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    val editable = !profile.busy && !proxy.active
                    val systemLabel = when (proxy.system) {
                        SystemProxyStatus.OFF -> if (proxy.status == ProxyStatus.READY) R.string.local_only else null
                        SystemProxyStatus.ACTIVE -> R.string.system_active
                        SystemProxyStatus.PERMISSION_REQUIRED -> R.string.system_needs_permission
                        SystemProxyStatus.EXISTING_PROXY -> R.string.system_existing
                        SystemProxyStatus.FAILED -> R.string.system_failed
                        SystemProxyStatus.RESTORE_REQUIRED -> R.string.system_restore_needed
                    }
                    systemLabel?.let { label ->
                        item {
                            Text(
                                stringResource(label),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (proxy.system == SystemProxyStatus.RESTORE_REQUIRED && editable) {
                        item { WatchButton(stringResource(R.string.system_restore), true, restoreNetwork) }
                    }
                    if (profile.hasSubscription) {
                        item { WatchButton(stringResource(R.string.nodes, profile.nodes.size), editable, openNodes) }
                        item { WatchButton(stringResource(R.string.refresh_subscription), editable, refresh) }
                    }
                    profile.error?.let { error ->
                        item {
                            Text(
                                stringResource(error),
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    item { WatchButton(stringResource(R.string.import_phone), editable, importPhone) }
                    item { WatchButton(stringResource(R.string.import_profile), editable, importProfile) }
                }
            }
        }
    }
}

@Composable
private fun WatchButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(label, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

@Composable
private fun NodeScreen(profile: ProfileState, active: Boolean, select: (String) -> Unit) {
    val scroll = rememberTransformingLazyColumnState()
    MaterialTheme(colorScheme = palette) {
        AppScaffold(timeText = {}) {
            ScreenScaffold(scrollState = scroll, contentPadding = PaddingValues(27.dp, 30.dp)) { padding ->
                TransformingLazyColumn(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    state = scroll,
                    contentPadding = padding,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { Text(stringResource(R.string.select_node), textAlign = TextAlign.Center) }
                    for (node in profile.nodes) item(key = node.id) {
                        Button(
                            onClick = { select(node.id) },
                            enabled = !profile.busy && !active,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            val label = if (node.id == profile.selectedId) {
                                stringResource(R.string.selected_node, node.name)
                            } else node.name
                            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Preview(device = "id:wearos_small_round")
@Composable
private fun ReadyPreview() {
    WatchScreen(ProxyState(ProxyStatus.READY, 42), ProfileState("Example", busy = false), {}, {}, {}, {}, {})
}

@Preview(device = "id:wearos_small_round", locale = "ru")
@Composable
private fun FirstRunPreview() {
    WatchScreen(ProxyState(), ProfileState(busy = false), {}, {}, {}, {}, {})
}
