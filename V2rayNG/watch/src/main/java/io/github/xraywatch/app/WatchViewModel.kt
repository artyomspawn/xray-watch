package io.github.xraywatch.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.xraywatch.transfer.ImportTransfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class NodeOption(val id: String, val name: String)

internal data class ProfileState(
    val name: String? = null,
    val busy: Boolean = true,
    val error: Int? = null,
    val nodes: List<NodeOption> = emptyList(),
    val selectedId: String? = null,
    val hasSubscription: Boolean = false,
)

internal class WatchViewModel(private val app: Application) : AndroidViewModel(app) {
    private val profileFile = ProfileFile(app.filesDir)
    private val subscriptions = SubscriptionClient()
    private var profiles = Profiles()
    private val mutableProfile = MutableStateFlow(ProfileState())
    val profile = mutableProfile.asStateFlow()
    val proxy = CoreProxyOnlyService.state
    private val preferences = app.getSharedPreferences("proxy_mode", Context.MODE_PRIVATE)
    private val requestSystemProxy = MutableStateFlow(preferences.getBoolean("system_proxy", false))
    val systemProxyRequested = requestSystemProxy.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                CoreProxyOnlyService.recoverSystemProxy(app)
                show(withContext(Dispatchers.IO) { profileFile.read() })
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableProfile.value = ProfileState(busy = false, error = R.string.error_storage)
            }
        }
    }

    fun importPending() = edit {
        val link = profileFile.readPending() ?: throw MissingImport()
        importLinkInto(it, link)
    }

    fun importFromPhone(link: String, complete: (Int) -> Unit) =
        edit(complete) { importLinkInto(it, link.trim().removePrefix("\uFEFF").trim()) }

    fun refresh() = edit { current ->
        val url = requireNotNull(current.subscription)
        current.replaceSubscription(url, subscriptions.download(url))
    }

    fun select(id: String) = edit { it.select(id) }

    fun phoneUnavailable() {
        mutableProfile.value = profile.value.copy(error = R.string.error_phone)
    }

    fun toggleSystemProxy() {
        if (proxy.value.active || profile.value.busy) return
        val requested = !requestSystemProxy.value
        preferences.edit().putBoolean("system_proxy", requested).apply()
        requestSystemProxy.value = requested
    }

    fun recoverNetwork() {
        if (proxy.value.active || profile.value.busy) return
        val before = profile.value
        mutableProfile.value = before.copy(busy = true)
        viewModelScope.launch {
            try {
                CoreProxyOnlyService.recoverSystemProxy(app)
            } finally {
                mutableProfile.value = before
            }
        }
    }

    private fun importLinkInto(current: Profiles, link: String): Profiles {
        require(link.length <= VlessProfile.MAX_LINK_LENGTH && link.none(Char::isISOControl))
        return if (link.startsWith("https://", ignoreCase = true)) {
            current.replaceSubscription(link, subscriptions.download(link))
        } else {
            Profiles.single(link)
        }
    }

    private fun edit(complete: (Int) -> Unit = {}, operation: (Profiles) -> Profiles) {
        if (profile.value.busy || proxy.value.active) {
            complete(ImportTransfer.BUSY)
            return
        }
        val before = profile.value
        val current = profiles
        mutableProfile.value = before.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                show(withContext(Dispatchers.IO) { profileFile.save(operation(current)) })
                complete(ImportTransfer.OK)
            } catch (error: CancellationException) {
                complete(ImportTransfer.FAILED)
                throw error
            } catch (error: Exception) {
                val label = when (error) {
                    is MissingImport -> R.string.error_pending
                    is UnsupportedSubscription -> R.string.error_subscription_format
                    is IllegalArgumentException -> R.string.error_profile
                    is SubscriptionDownloadFailure -> R.string.error_subscription
                    else -> R.string.error_storage
                }
                mutableProfile.value = before.copy(error = label)
                complete(if (error is IllegalArgumentException) ImportTransfer.INVALID else ImportTransfer.FAILED)
            }
        }
    }

    private fun show(next: Profiles) {
        profiles = next
        mutableProfile.value = ProfileState(
            name = next.selected?.profile?.name,
            busy = false,
            nodes = next.nodes.map { NodeOption(it.id, it.profile.name) },
            selectedId = next.selectedId,
            hasSubscription = next.subscription != null,
        )
    }

    fun toggle() {
        val current = proxy.value.status
        if (current == ProxyStatus.STOPPING || profile.value.busy || profile.value.name == null) return
        val action = if (proxy.value.active) CoreProxyOnlyService.ACTION_STOP else CoreProxyOnlyService.ACTION_START
        try {
            CoreProxyOnlyService.command(app, action, requestSystemProxy.value)
        } catch (_: IllegalStateException) {
            mutableProfile.value = profile.value.copy(error = R.string.error_core)
        } catch (_: SecurityException) {
            mutableProfile.value = profile.value.copy(error = R.string.error_core)
        }
    }

    private class MissingImport : Exception()
}
