package io.github.xraywatch.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ProfileState(
    val name: String? = null,
    val busy: Boolean = true,
    val error: Int? = null,
)

internal class WatchViewModel(private val app: Application) : AndroidViewModel(app) {
    private val profileFile = ProfileFile(app)
    private val mutableProfile = MutableStateFlow(ProfileState())
    val profile = mutableProfile.asStateFlow()
    val proxy = CoreProxyOnlyService.state

    init {
        viewModelScope.launch {
            mutableProfile.value = try {
                ProfileState(withContext(Dispatchers.IO) { profileFile.read()?.name }, busy = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ProfileState(busy = false, error = R.string.error_storage)
            }
        }
    }

    fun import(uri: Uri) {
        if (profile.value.busy || proxy.value.active) return
        val before = profile.value
        mutableProfile.value = before.copy(busy = true, error = null)
        viewModelScope.launch {
            mutableProfile.value = try {
                val name = withContext(Dispatchers.IO) {
                    val stream = app.contentResolver.openInputStream(uri) ?: throw java.io.IOException()
                    stream.use { profileFile.import(it).name }
                }
                ProfileState(name, busy = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: IllegalArgumentException) {
                before.copy(error = R.string.error_profile)
            } catch (_: Exception) {
                before.copy(error = R.string.error_storage)
            }
        }
    }

    fun toggle() {
        val current = proxy.value.status
        if (current == ProxyStatus.STOPPING || profile.value.busy || profile.value.name == null) return
        val action = if (proxy.value.active) CoreProxyOnlyService.ACTION_STOP else CoreProxyOnlyService.ACTION_START
        try {
            CoreProxyOnlyService.command(app, action)
        } catch (_: IllegalStateException) {
            mutableProfile.value = profile.value.copy(error = R.string.error_core)
        } catch (_: SecurityException) {
            mutableProfile.value = profile.value.copy(error = R.string.error_core)
        }
    }
}
