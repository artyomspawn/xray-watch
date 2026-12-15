package io.github.xraywatch.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.xraywatch.transfer.ImportTransfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class NodeOption(val id: String, val name: String, val favorite: Boolean)

internal data class ProfileState(
    val name: String? = null,
    val busy: Boolean = true,
    val error: Int? = null,
    val nodes: List<NodeOption> = emptyList(),
    val selectedId: String? = null,
    val hasSubscription: Boolean = false,
) {
    val hasProfile: Boolean get() = name != null || nodes.isNotEmpty()
}

internal class WatchViewModel(private val app: Application) : AndroidViewModel(app) {
    private val profileFile = ProfileFile(app.filesDir)
    private val subscriptions = SubscriptionClient()
    private val mutableProfile = MutableStateFlow(ProfileState())
    val profile = mutableProfile.asStateFlow()
    val proxy = CoreProxyOnlyService.state

    private var editing = false

    init {
        viewModelScope.launch {
            try {
                CoreProxyOnlyService.recoverSystemProxy(app)
                ProfileFile.changes.collectLatest {
                    val saved = withContext(Dispatchers.IO) { profileFile.read() }
                    if (!editing) show(saved)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableProfile.value = ProfileState(busy = false, error = R.string.error_storage)
            }
        }
    }

    fun importPending() = downloadAndSave {
        val link = profileFile.readPending() ?: throw MissingImport()
        importLinkInto(it, link)
    }

    fun importFromPhone(link: String, complete: (Int) -> Unit) =
        downloadAndSave(complete) { importLinkInto(it, link.trim().removePrefix("\uFEFF").trim()) }

    fun refresh() = downloadAndSave { current ->
        val url = requireNotNull(current.subscription)
        current.replaceSubscription(url, subscriptions.download(url))
    }

    fun select(id: String?) = edit { profileFile.update { it.select(id) } }

    fun toggleFavorite(id: String) = edit { profileFile.update { it.toggleFavorite(id) } }

    fun phoneUnavailable() {
        mutableProfile.value = profile.value.copy(error = R.string.error_phone)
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

    private fun downloadAndSave(complete: (Int) -> Unit = {}, load: (Profiles) -> Profiles) = edit(complete) {
        val updated = load(profileFile.read())
        profileFile.update { updated }
    }

    private fun edit(complete: (Int) -> Unit = {}, save: () -> Profiles) {
        if (profile.value.busy || proxy.value.active) {
            complete(ImportTransfer.BUSY)
            return
        }
        val before = profile.value
        editing = true
        mutableProfile.value = before.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { save() }
                show(saved)
                SubscriptionRefreshJob.schedule(app, saved.subscription != null)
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
            } finally {
                editing = false
            }
        }
    }

    private fun show(next: Profiles) {
        mutableProfile.value = ProfileState(
            name = next.selected?.profile?.name,
            busy = false,
            nodes = next.nodes.map { NodeOption(it.id, it.profile.name, it.id in next.favorites) }
                .sortedByDescending { it.favorite },
            selectedId = next.selectedId,
            hasSubscription = next.subscription != null,
        )
    }

    fun toggle() {
        setProxyEnabled(!proxy.value.active)
    }

    fun setProxyEnabled(enabled: Boolean) {
        val current = proxy.value
        if (current.status == ProxyStatus.STOPPING || current.active == enabled ||
            profile.value.busy || !profile.value.hasProfile
        ) return
        val action = if (enabled) CoreProxyOnlyService.ACTION_START else CoreProxyOnlyService.ACTION_STOP
        try {
            CoreProxyOnlyService.command(app, action)
        } catch (_: IllegalStateException) {
            mutableProfile.value = profile.value.copy(error = R.string.error_core)
        } catch (_: SecurityException) {
            mutableProfile.value = profile.value.copy(error = R.string.error_core)
        }
    }

    private class MissingImport : Exception()
}
