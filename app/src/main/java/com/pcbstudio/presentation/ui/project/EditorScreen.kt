package com.pcbstudio.presentation.ui.project

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pcbstudio.R
import com.pcbstudio.data.settings.SheetTheme
import com.pcbstudio.domain.graphics.Palette
import com.pcbstudio.presentation.components.CanvasState
import com.pcbstudio.presentation.icons.AppIcons
import com.pcbstudio.presentation.ui.pcb.PcbEditorScreen
import com.pcbstudio.presentation.ui.schematic.SchematicEditorScreen
import com.pcbstudio.presentation.ui.settings.SettingsSheet
import com.pcbstudio.presentation.ui.simulator.SimulatorScreen
import com.pcbstudio.presentation.ui.viewer3d.Viewer3DScreen

/** Container for one open project: name in the title (tap to rename), undo/redo, export, settings and four tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(onBack: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showBom by remember { mutableStateOf(false) }
    var exportType by rememberSaveable { mutableStateOf<ExportType?>(null) }
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val type = exportType
        if (uri != null && type != null) viewModel.export(context.applicationContext, uri, type)
    }
    val schematicView = remember { CanvasState() }
    val pcbView = remember { CanvasState() }
    val dark = when (settings.sheet) {
        SheetTheme.AUTO -> isSystemInDarkTheme(); SheetTheme.PAPER -> false; SheetTheme.DARK -> true
    }
    val palette = if (dark) Palette.DARK else Palette.PAPER
    val tabs = listOf(
        Triple(R.string.schematic, AppIcons.Schematic, 0), Triple(R.string.pcb, AppIcons.Board, 1),
        Triple(R.string.view3d, AppIcons.Cube, 2), Triple(R.string.simulator, AppIcons.Wave, 3),
    )

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { IconButton(onBack) { Icon(AppIcons.Back, stringResource(R.string.back)) } },
                    title = {
                        Text(state.name.ifEmpty { stringResource(R.string.untitled) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.clickable(enabled = state.loaded) { renaming = true })
                    },
                    actions = {
                        IconButton(viewModel::undo, enabled = state.canUndo) { Icon(AppIcons.Undo, stringResource(R.string.undo)) }
                        IconButton(viewModel::redo, enabled = state.canRedo) { Icon(AppIcons.Redo, stringResource(R.string.redo)) }
                        Box {
                            IconButton({ menu = true }, enabled = state.loaded) { Icon(AppIcons.Export, stringResource(R.string.export)) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.bom)) }, { menu = false; showBom = true })
                                ExportType.entries.forEach { type ->
                                    DropdownMenuItem({ Text(type.fileName) }, { menu = false; exportType = type; saver.launch(type.fileName) })
                                }
                            }
                        }
                        IconButton({ showSettings = true }) { Icon(AppIcons.Settings, stringResource(R.string.settings)) }
                    },
                )
                if (state.busy || !state.loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        bottomBar = {
            NavigationBar {
                tabs.forEach { (label, icon, index) ->
                    NavigationBarItem(tab == index, { tab = index }, { Icon(icon, null) }, label = { Text(stringResource(label)) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> SchematicEditorScreen(state.design, settings, palette, schematicView, viewModel::editSchematic, viewModel::movePart, viewModel::rotatePart, viewModel::edit)
                1 -> PcbEditorScreen(state, settings, pcbView, viewModel::edit, viewModel::autoroute)
                2 -> state.board?.let {
                    Viewer3DScreen(it, state.design, settings.boardColor.mask, com.pcbstudio.engine.render3d.MeshFactory.contrastTrace(settings.boardColor.mask), settings.finish.base)
                }
                else -> SimulatorScreen(state.design)
            }
        }
    }
    if (renaming) {
        NameDialog(stringResource(R.string.rename), state.name, stringResource(R.string.save), { renaming = false }) {
            renaming = false; viewModel.rename(it)
        }
    }
    if (showBom) BomDialog(state.design, { prices -> viewModel.edit { it.copy(prices = prices) } }, { showBom = false })
    if (showSettings) SettingsSheet(onDismiss = { showSettings = false })
    state.message?.let {
        AlertDialog(onDismissRequest = viewModel::dismissMessage, text = { Text(it) },
            confirmButton = { TextButton(viewModel::dismissMessage) { Text("OK") } })
    }
}
