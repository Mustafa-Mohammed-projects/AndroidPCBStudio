package com.pcbstudio.presentation.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth as fillWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import com.pcbstudio.presentation.ui.library.PartEditorDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pcbstudio.data.library.UserFile
import com.pcbstudio.data.library.UserLibraryRepository
import com.pcbstudio.data.settings.SettingsRepository
import com.pcbstudio.presentation.icons.AppIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import com.pcbstudio.R
import com.pcbstudio.data.settings.AppSettings
import com.pcbstudio.data.settings.SheetTheme
import com.pcbstudio.engine.render2d.BoardColor
import com.pcbstudio.engine.render2d.Finish

private fun BoardColor.label() = when (this) {
    BoardColor.GREEN -> R.string.color_green; BoardColor.BLUE -> R.string.color_blue; BoardColor.BLACK -> R.string.color_black
    BoardColor.RED -> R.string.color_red; BoardColor.PURPLE -> R.string.color_purple; BoardColor.WHITE -> R.string.color_white
    BoardColor.YELLOW -> R.string.color_yellow
}

/** State for the settings sheet: preferences plus the user's imported components. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val library: UserLibraryRepository,
) : ViewModel() {
    val settings = settingsRepository.settings
    val files = library.files
    /** Last import result: a success summary or the error text. */
    val message = MutableStateFlow<Pair<Boolean, String>?>(null)

    fun update(change: (AppSettings) -> AppSettings) = settingsRepository.update(change)

    fun import(uri: android.net.Uri) = viewModelScope.launch {
        runCatching { library.import(uri) }
            .onSuccess { parts -> message.value = true to parts.joinToString { it.name } }
            .onFailure { message.value = false to (it.message ?: it.javaClass.simpleName) }
    }

    fun importKiCad(symbols: android.net.Uri?, footprint: android.net.Uri?) = viewModelScope.launch {
        runCatching { library.importKiCad(symbols, footprint) }
            .onSuccess { parts -> message.value = true to parts.joinToString { it.name } }
            .onFailure { message.value = false to (it.message ?: it.javaClass.simpleName) }
    }

    fun save(spec: com.pcbstudio.engine.library.PartSpec) = viewModelScope.launch {
        runCatching { library.save(spec) }
            .onSuccess { parts -> message.value = true to parts.joinToString { it.name } }
            .onFailure { message.value = false to (it.message ?: it.javaClass.simpleName) }
    }

    fun remove(file: UserFile) = viewModelScope.launch { runCatching { library.remove(file) } }
}

/** Bottom sheet with board colour, pad finish, sheet theme, grid options and component import. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(onDismiss: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val onChange = viewModel::update
    var removing by remember { mutableStateOf<UserFile?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) viewModel.import(uri) }
    var kicadSymbols by remember { mutableStateOf<android.net.Uri?>(null) }
    var kicadFootprint by remember { mutableStateOf<android.net.Uri?>(null) }
    var editingPart by remember { mutableStateOf(false) }
    val symbolPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) kicadSymbols = uri }
    val footprintPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) kicadFootprint = uri }
    if (editingPart) PartEditorDialog(onDismiss = { editingPart = false }, onSave = { viewModel.save(it); editingPart = false })
    removing?.let { f ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text(f.components.joinToString { it.name }) },
            text = { Text(stringResource(R.string.remove_component_confirm)) },
            confirmButton = { TextButton({ viewModel.remove(f); removing = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ removing = null }) { Text(stringResource(R.string.cancel)) } })
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge)

            Text(stringResource(R.string.board_color), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BoardColor.entries.forEach { c ->
                    val chosen = c == settings.boardColor
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { onChange { it.copy(boardColor = c) } }.padding(4.dp)) {
                        Box(Modifier.size(44.dp).shadow(if (chosen) 4.dp else 0.dp, CircleShape).clip(CircleShape)
                            .background(Color(0xFF000000.toInt() or c.mask))
                            .border(BorderStroke(if (chosen) 3.dp else 1.dp,
                                if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline), CircleShape))
                        Text(stringResource(c.label()), style = MaterialTheme.typography.labelSmall,
                            color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Text(stringResource(R.string.finish), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(settings.finish == Finish.GOLD, { onChange { it.copy(finish = Finish.GOLD) } }, { Text(stringResource(R.string.finish_gold)) })
                FilterChip(settings.finish == Finish.SILVER, { onChange { it.copy(finish = Finish.SILVER) } }, { Text(stringResource(R.string.finish_silver)) })
            }

            Text(stringResource(R.string.sheet_theme), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(SheetTheme.AUTO to R.string.sheet_auto, SheetTheme.PAPER to R.string.sheet_paper, SheetTheme.DARK to R.string.sheet_dark)
                    .forEach { (t, label) -> FilterChip(settings.sheet == t, { onChange { it.copy(sheet = t) } }, { Text(stringResource(label)) }) }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.show_grid), style = MaterialTheme.typography.bodyLarge)
                Switch(settings.showGrid, { v -> onChange { it.copy(showGrid = v) } })
            }

            Text(stringResource(R.string.my_components), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.my_components_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton({ editingPart = true }, Modifier.fillWidth()) { Text(stringResource(R.string.new_part)) }
            Text(stringResource(R.string.kicad_import), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.kicad_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ symbolPicker.launch(arrayOf("*/*")) }, Modifier.weight(1f)) {
                    Text(if (kicadSymbols != null) "✓ " + stringResource(R.string.kicad_symbol) else stringResource(R.string.kicad_symbol))
                }
                OutlinedButton({ footprintPicker.launch(arrayOf("*/*")) }, Modifier.weight(1f)) {
                    Text(if (kicadFootprint != null) "✓ " + stringResource(R.string.kicad_footprint) else stringResource(R.string.kicad_footprint))
                }
            }
            OutlinedButton({ viewModel.importKiCad(kicadSymbols, kicadFootprint); kicadSymbols = null; kicadFootprint = null },
                Modifier.fillWidth(), enabled = kicadSymbols != null || kicadFootprint != null) { Text(stringResource(R.string.kicad_import_go)) }
            OutlinedButton({ picker.launch(arrayOf("*/*")) }, Modifier.fillWidth()) {
                Icon(AppIcons.Import, null, Modifier.size(18.dp)); Text(stringResource(R.string.import_component), Modifier.padding(start = 8.dp))
            }
            message?.let { (ok, text) ->
                Text(
                    if (ok) stringResource(R.string.import_ok, text) else stringResource(R.string.import_failed, text),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            files.forEach { f ->
                Row(Modifier.fillWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.components.joinToString { it.name }, style = MaterialTheme.typography.bodyMedium)
                        Text(f.components.mapNotNull { it.customCategory }.distinct().joinToString().ifEmpty { f.components.first().categoryName },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ removing = f }) { Icon(AppIcons.Delete, stringResource(R.string.delete)) }
                }
            }
        }
    }
}

