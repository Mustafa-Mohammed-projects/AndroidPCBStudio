package com.pcbstudio.presentation.ui.project

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pcbstudio.R
import com.pcbstudio.presentation.ui.pcb.PcbEditorScreen
import com.pcbstudio.presentation.ui.schematic.SchematicEditorScreen
import com.pcbstudio.presentation.ui.simulator.SimulatorScreen
import com.pcbstudio.presentation.ui.viewer3d.Viewer3DScreen

/** Tabbed container for one open project. */
@Composable
fun EditorScreen(onBack: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var exportType by rememberSaveable { mutableStateOf<ExportType?>(null) }
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val type = exportType
        if (uri != null && type != null) viewModel.export(context.applicationContext, uri, type)
    }
    val titles = listOf(R.string.schematic, R.string.pcb, R.string.view3d, R.string.simulator)

    Scaffold(topBar = {
        Column(Modifier.statusBarsPadding()) {
            Row {
                TextButton(onBack) { Text(stringResource(R.string.back)) }
                TextButton(viewModel::undo, enabled = state.canUndo) { Text(stringResource(R.string.undo)) }
                TextButton(viewModel::redo, enabled = state.canRedo) { Text(stringResource(R.string.redo)) }
                Box {
                    TextButton({ menu = true }, enabled = state.loaded) { Text(stringResource(R.string.export)) }
                    DropdownMenu(menu, { menu = false }) {
                        ExportType.entries.forEach { type ->
                            DropdownMenuItem({ Text(type.fileName) }, { menu = false; exportType = type; saver.launch(type.fileName) })
                        }
                    }
                }
            }
            ScrollableTabRow(tab) {
                titles.forEachIndexed { i, title -> Tab(tab == i, { tab = i }, text = { Text(stringResource(title)) }) }
            }
            if (state.busy || !state.loaded) LinearProgressIndicator()
        }
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> SchematicEditorScreen(state.design.schematic, viewModel::editSchematic)
                1 -> PcbEditorScreen(state, viewModel::edit, viewModel::autoroute)
                2 -> state.board?.let { Viewer3DScreen(it, state.design) }
                else -> SimulatorScreen()
            }
        }
    }
    state.message?.let {
        AlertDialog(onDismissRequest = viewModel::dismissMessage, text = { Text(it) },
            confirmButton = { TextButton(viewModel::dismissMessage) { Text("OK") } })
    }
}
