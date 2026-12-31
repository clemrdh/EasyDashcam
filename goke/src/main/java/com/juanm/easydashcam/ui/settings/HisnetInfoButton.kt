package com.juanm.easydashcam.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.juanm.easydashcam.R
import com.juanm.easydashcam.core.net.GokeControl
import com.juanm.easydashcam.core.net.HisnetInfo
import com.juanm.easydashcam.core.net.HisnetReader
import com.juanm.easydashcam.core.net.MissingSdWifi
import com.juanm.easydashcam.core.net.Parameter
import com.juanm.easydashcam.core.net.SdClient
import com.juanm.easydashcam.core.net.SdHttpError
import com.juanm.easydashcam.core.net.Setting
import com.juanm.easydashcam.core.net.UnknownHisnet
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class Panel(
    val info: HisnetInfo? = null,
    val status: String = "",
    val options: List<Setting> = emptyList(),
    val busy: Boolean = false,
    val message: String = ""
)

internal class HisnetViewModel(private val app: Application) : AndroidViewModel(app) {
    private val current = MutableStateFlow(Panel())
    val result = current.asStateFlow()

    fun refresh() = execute(Panel()) { camera ->
        val info = HisnetReader(camera::readHisnet).identify()
        current.update { it.copy(info = info) }
        val controls = camera.control()
        val state = try {
            controls.state().describe()
        } catch (_: IOException) {
            ""
        }
        current.update { it.copy(status = state) }
        if (info.model == GokeControl.MODEL) readOptions(controls)
    }

    private fun readOptions(controls: GokeControl) {
        for (key in Parameter.entries) {
            val value = try {
                controls.setting(key)
            } catch (_: SdHttpError) {
                null
            }
            if (value != null) current.update { it.copy(options = it.options + value) }
        }
        if (current.value.options.isEmpty()) {
            current.update { it.copy(message = "Aucun paramètre reconnu sur cette version du firmware.") }
        }
    }

    fun save(setting: Setting, choice: String) = execute(current.value.copy(message = "")) { camera ->
        val saved = camera.control().apply(setting, choice)
        if (saved) {
            current.update { page ->
                page.copy(
                    message = "Valeur confirmée par la caméra · ${setting.key.title} · ${setting.label(choice)}",
                    options = page.options.map { if (it == setting) it.copy(value = choice) else it }
                )
            }
        } else {
            current.update { it.copy(message = "Modification non confirmée. Actualise les valeurs.") }
        }
    }

    private fun execute(page: Panel, task: (SdClient) -> Unit) {
        if (current.value.busy) return
        current.value = page.copy(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                task(SdClient.connect(app))
            } catch (e: IOException) {
                val reason = when (e) {
                    is SdHttpError -> app.getString(R.string.sd_http, e.code)
                    is MissingSdWifi -> app.getString(R.string.sd_wifi)
                    is UnknownHisnet -> app.getString(R.string.hisnet_unknown)
                    else -> app.getString(R.string.hisnet_unavailable)
                }
                current.update { it.copy(message = reason + " Actualise les valeurs.") }
            } catch (_: SecurityException) {
                current.update { it.copy(message = app.getString(R.string.sd_denied)) }
            } finally {
                current.update { it.copy(busy = false) }
            }
        }
    }
}

@Composable
internal fun GokeSettings(vm: HisnetViewModel = viewModel()) {
    val page by vm.result.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.refresh() }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.hisnet_title), style = MaterialTheme.typography.titleLarge)
        if (page.status.isNotEmpty()) Text(page.status)
        if (page.busy) CircularProgressIndicator()
        if (page.message.isNotEmpty()) Text(page.message, color = MaterialTheme.colorScheme.primary)
        page.options.forEach { entry ->
            SettingRow(entry, !page.busy) { vm.save(entry, it) }
        }
        OutlinedButton(onClick = vm::refresh, enabled = !page.busy) {
            Text(stringResource(R.string.sd_refresh))
        }
        page.info?.let { CameraDetails(it, page.options.isEmpty()) }
        Text(stringResource(R.string.goke_local), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SettingRow(entry: Setting, enabled: Boolean, save: (String) -> Unit) {
    var open by remember(entry) { mutableStateOf(false) }
    var selected by remember(entry) { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(entry.key.title, modifier = Modifier.weight(1f))
        TextButton(onClick = { open = true }, enabled = enabled && entry.values.isNotEmpty()) {
            Text(entry.label(entry.value) + if (entry.values.isEmpty()) "" else " ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entry.values.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(entry.label(choice)) },
                    enabled = choice != entry.value,
                    onClick = {
                        open = false
                        selected = choice
                    }
                )
            }
        }
    }
    selected?.let { choice ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(entry.key.title) },
            text = {
                Text(
                    "${entry.label(entry.value)} → ${entry.label(choice)}\n\n" +
                        "Appliquer ce changement à la caméra ? Il peut affecter les prochains enregistrements."
                )
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Annuler") } },
            confirmButton = {
                TextButton(onClick = {
                    selected = null
                    save(choice)
                }) { Text("Appliquer") }
            }
        )
    }
}

@Composable
private fun CameraDetails(info: HisnetInfo, detail: Boolean) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            info.model?.let { Text(stringResource(R.string.hisnet_model, it)) }
            info.product?.let { Text(stringResource(R.string.hisnet_product, it)) }
            info.firmware?.let { Text(stringResource(R.string.hisnet_firmware, it)) }
            info.hardware?.let { Text(stringResource(R.string.hisnet_hw, it)) }
            info.platform?.let { Text(stringResource(R.string.hisnet_soc, it)) }
            if (detail) {
                info.audio?.let { Text(stringResource(R.string.hisnet_audio, it)) }
                info.choices?.let { Text(stringResource(R.string.hisnet_values, it)) }
            }
        }
    }
}
