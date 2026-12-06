package io.github.xraywatch.phone

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.xraywatch.transfer.ImportTransfer
import io.github.xraywatch.transfer.readTextBounded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ImportActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[ImportViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        acceptShare(intent)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) model.readFile(uri)
            }
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().imePadding()
                            .verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.phone_app_name), style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(R.string.phone_instruction))
                        OutlinedTextField(
                            value = state.link,
                            onValueChange = model::edit,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.phone_link)) },
                            maxLines = 4,
                            enabled = !state.busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        )
                        OutlinedButton(
                            onClick = { model.scanQr(this@ImportActivity) },
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.phone_scan_qr)) }
                        OutlinedButton(
                            onClick = {
                                try {
                                    picker.launch(arrayOf("text/plain"))
                                } catch (_: ActivityNotFoundException) {
                                    model.fileError()
                                }
                            },
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.phone_select_file)) }
                        Button(
                            onClick = model::send,
                            enabled = !state.busy && state.link.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(if (state.busy) R.string.phone_wait else R.string.phone_send))
                        }
                        state.feedback?.let { Text(stringResource(it)) }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptShare(intent)
    }

    private fun acceptShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val link = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return
        intent.removeExtra(Intent.EXTRA_TEXT)
        model.edit(link)
    }
}

internal data class ImportState(val link: String = "", val busy: Boolean = false, val feedback: Int? = null)

internal class ImportViewModel(private val app: Application) : AndroidViewModel(app) {
    private val mutableState = MutableStateFlow(ImportState())
    val state = mutableState.asStateFlow()

    fun edit(link: String) {
        if (state.value.busy) return
        mutableState.value = if (link.length <= ImportTransfer.MAX_BYTES) ImportState(link)
        else state.value.copy(feedback = R.string.phone_invalid)
    }

    fun fileError() {
        mutableState.value = state.value.copy(busy = false, feedback = R.string.phone_file_error)
    }

    fun scanQr(context: Context) {
        val current = state.value
        if (current.busy) return
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        mutableState.value = current.copy(busy = true, feedback = null)
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnCompleteListener { result ->
                mutableState.value = when {
                    result.isCanceled -> current
                    !result.isSuccessful -> current.copy(feedback = R.string.phone_qr_failed)
                    else -> {
                        val link = result.result.rawValue?.toImportLink()
                        if (link == null) current.copy(feedback = R.string.phone_invalid)
                        else ImportState(link)
                    }
                }
            }
    }

    fun readFile(uri: Uri) {
        if (state.value.busy) return
        mutableState.value = state.value.copy(busy = true, feedback = null)
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    requireNotNull(app.contentResolver.openInputStream(uri)).use { it.readTextBounded() }
                }
                mutableState.value = ImportState(text)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                fileError()
            }
        }
    }

    fun send() {
        val current = state.value
        if (current.busy) return
        val link = current.link.toImportLink()
        if (link == null) {
            mutableState.value = current.copy(feedback = R.string.phone_invalid)
            return
        }
        val bytes = link.toByteArray(Charsets.UTF_8)
        mutableState.value = current.copy(busy = true, feedback = null)
        Wearable.getCapabilityClient(app)
            .getCapability(ImportTransfer.CAPABILITY, CapabilityClient.FILTER_REACHABLE)
            .addOnCompleteListener { task ->
                val available = if (task.isSuccessful) task.result.nodes else emptySet()
                val nearby = available.filter { it.isNearby }
                val watch = if (nearby.isNotEmpty()) nearby.singleOrNull() else available.singleOrNull()
                if (watch == null) {
                    val error = if (available.size > 1) R.string.phone_multiple else R.string.phone_unavailable
                    mutableState.value = current.copy(feedback = error)
                } else {
                    Wearable.getMessageClient(app).sendRequest(watch.id, ImportTransfer.PATH, bytes)
                        .addOnCompleteListener { result ->
                            val reply = if (result.isSuccessful) result.result.singleOrNull()?.toInt() else null
                            val message = when (reply) {
                                ImportTransfer.OK -> R.string.phone_imported
                                ImportTransfer.BUSY -> R.string.phone_busy
                                ImportTransfer.INVALID -> R.string.phone_invalid
                                ImportTransfer.FAILED -> R.string.phone_import_error
                                else -> R.string.phone_unavailable
                            }
                            mutableState.value = ImportState(if (reply == ImportTransfer.OK) "" else current.link, feedback = message)
                        }
                }
            }
    }
}

internal fun String.toImportLink(): String? {
    val link = trim()
    if (!(link.startsWith("https://", true) || link.startsWith("vless://", true)) ||
        link.any(Char::isISOControl) ||
        link.toByteArray(Charsets.UTF_8).size > ImportTransfer.MAX_BYTES
    ) return null
    return link
}
