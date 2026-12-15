package io.github.xraywatch.app

import android.content.ComponentName
import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography.BODY_LARGE
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ProxyTileService : Material3TileService() {
    override suspend fun MaterialScope.tileResponse(requestParams: TileRequest): Tile {
        val state = CoreProxyOnlyService.state.value
        val waiting = state.status == ProxyStatus.STARTING || state.status == ProxyStatus.STOPPING
        val status = when (state.status) {
            ProxyStatus.READY -> R.string.tile_connected
            ProxyStatus.CORE_ERROR -> R.string.tile_failed
            else -> state.status.label
        }
        val token = if (waiting) null else withContext(Dispatchers.IO) { launchToken(this@ProxyTileService) }
        val selected = state.server ?: withContext(Dispatchers.IO) {
            try {
                val profiles = ProfileFile(filesDir).read()
                profiles.selected?.profile?.name ?: getString(
                    if (profiles.nodes.isEmpty()) R.string.no_profile else R.string.auto_server,
                )
            } catch (error: Exception) {
                android.util.Log.w("XrayWatchRust", "Tile: " + error.javaClass.simpleName)
                getString(R.string.error_storage)
            }
        }
        val subtitle = getString(R.string.tile_info, getString(status), selected.take(22))
        val button = if (state.active) R.string.tile_disconnect else R.string.tile_connect

        return Tile.Builder().setTileTimeline(
            Timeline.fromLayoutElement(
                primaryLayout(
                    titleSlot = { text(getString(R.string.app_name).layoutString) },
                    mainSlot = { text(subtitle.layoutString, typography = BODY_LARGE, maxLines = 2) },
                    bottomSlot = token?.let {
                        {
                            textEdgeButton(
                                onClick = clickable(
                                    ActionBuilders.launchAction(
                                        ComponentName(this@ProxyTileService, WatchActivity::class.java),
                                        mapOf(
                                            EXTRA_TOKEN to ActionBuilders.stringExtra(it),
                                            EXTRA_ENABLE to ActionBuilders.booleanExtra(!state.active),
                                        ),
                                    ),
                                ),
                                labelContent = { text(getString(button).layoutString) },
                            )
                        }
                    },
                ),
            ),
        ).setFreshnessIntervalMillis(60_000).build()
    }

    companion object {
        internal const val EXTRA_TOKEN = "io.github.xraywatch.rust.TILE_TOKEN"
        internal const val EXTRA_ENABLE = "io.github.xraywatch.rust.TILE_ENABLE"
        private const val TOKEN_KEY = "launch_token"

        // The tile renderer must launch an exported activity on older Wear OS.
        // Only a launch with the private token may change proxy state.
        @Synchronized
        private fun launchToken(context: Context): String? {
            val prefs = context.getSharedPreferences("proxy_tile", Context.MODE_PRIVATE)
            prefs.getString(TOKEN_KEY, null)?.let { return it }
            val token = UUID.randomUUID().toString()
            return token.takeIf { prefs.edit().putString(TOKEN_KEY, it).commit() }
        }

        internal fun acceptsToken(context: Context, token: String): Boolean =
            context.getSharedPreferences("proxy_tile", Context.MODE_PRIVATE).getString(TOKEN_KEY, null) == token
    }
}
