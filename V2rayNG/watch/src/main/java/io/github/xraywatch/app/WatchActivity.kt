package io.github.xraywatch.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text

class WatchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[WatchViewModel::class.java]
        setContent {
            val proxy by model.proxy.collectAsStateWithLifecycle()
            val profile by model.profile.collectAsStateWithLifecycle()
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri?.let(model::import)
            }
            val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                model.toggle()
            }
            WatchScreen(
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
                importProfile = {
                    try {
                        picker.launch(arrayOf("text/plain"))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this, R.string.error_picker, Toast.LENGTH_LONG).show()
                    }
                },
            )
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
private fun WatchScreen(proxy: ProxyState, profile: ProfileState, toggle: () -> Unit, importProfile: () -> Unit) {
    val scroll = rememberTransformingLazyColumnState()
    MaterialTheme(colorScheme = palette) {
        AppScaffold {
            ScreenScaffold(scrollState = scroll, contentPadding = PaddingValues(24.dp, 28.dp)) { padding ->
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
                    item {
                        val action = if (proxy.active) R.string.stop_proxy else R.string.start_proxy
                        IconButton(
                            onClick = toggle,
                            enabled = profile.name != null && !profile.busy && proxy.status != ProxyStatus.STOPPING,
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
                        val name = profile.name ?: stringResource(
                            if (profile.busy) R.string.profile_loading else R.string.no_profile,
                        )
                        Text(
                            name,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                    proxy.delayMs?.let { delay ->
                        item { Text(stringResource(R.string.delay, delay)) }
                    }
                    item {
                        Button(
                            onClick = importProfile,
                            enabled = !profile.busy && !proxy.active,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(
                                stringResource(R.string.import_profile),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                            )
                        }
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
                    item {
                        val muted = MaterialTheme.colorScheme.onSurfaceVariant
                        val small = MaterialTheme.typography.bodySmall
                        Text(
                            stringResource(R.string.ports, VlessProfile.HTTP_PORT, VlessProfile.SOCKS_PORT),
                            color = muted, style = small, textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Text(
                            stringResource(R.string.local_only),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Text(
                            stringResource(R.string.probe),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Preview(device = "id:wearos_small_round")
@Composable
private fun ReadyPreview() {
    WatchScreen(ProxyState(ProxyStatus.READY, 42), ProfileState("Example", busy = false), {}, {})
}
