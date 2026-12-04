package com.pcbstudio.presentation.ui.pcb

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.data.settings.AppSettings
import com.pcbstudio.domain.graphics.Bounds
import com.pcbstudio.domain.graphics.Palette
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.render2d.PcbScene
import com.pcbstudio.engine.render2d.PcbStyle
import com.pcbstudio.engine.render2d.ViewMode
import com.pcbstudio.engine.schematic.GridSize
import com.pcbstudio.engine.schematic.snap
import com.pcbstudio.presentation.components.CanvasState
import com.pcbstudio.presentation.components.EditorCanvas
import com.pcbstudio.presentation.components.drawShapes
import com.pcbstudio.presentation.icons.AppIcons
import com.pcbstudio.presentation.ui.project.EditorState

/**
 * PCB view. REALISTIC shows the finished board (mask colour from settings, silkscreen, component bodies);
 * LAYOUT is the editing view with layer colours. Drag a footprint to move it, tap to select, rotate with the button.
 */
@Composable
fun PcbEditorScreen(
    state: EditorState,
    settings: AppSettings,
    canvas: CanvasState,
    onEdit: ((Design) -> Design) -> Unit,
    onAutoroute: () -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(ViewMode.REALISTIC) }
    var showTop by rememberSaveable { mutableStateOf(true) }
    var showBottom by rememberSaveable { mutableStateOf(true) }
    var showRatsnest by rememberSaveable { mutableStateOf(true) }
    var showSilk by rememberSaveable { mutableStateOf(true) }
    var showDrc by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var dragRef by remember { mutableStateOf<String?>(null) }
    var dragTo by remember { mutableStateOf<Point?>(null) }
    var fitted by remember { mutableStateOf(false) }
    val design = state.design
    val dark = isSystemInDarkTheme()

    // During a drag the board is rebuilt with the moved footprint so pads, airwires and bodies follow the finger.
    val previewDesign = remember(design, dragRef, dragTo) {
        val ref = dragRef; val to = dragTo
        if (ref != null && to != null) DesignUseCases.moveFootprint(design, ref, to) else design
    }
    val board = remember(previewDesign, state.board) { if (previewDesign === design) state.board else DesignUseCases.board(previewDesign) }
    val style = PcbStyle(settings.boardColor, settings.finish, mode, showTop, showBottom, showSilk, true, showRatsnest)
    val scene = remember(board, previewDesign, style, state.name, state.violations, selected) {
        board?.let { b ->
            PcbScene.build(b, DesignUseCases.placements(previewDesign), style, state.name, state.violations.map { it.at }, selected)
        }.orEmpty()
    }
    val area = Bounds(-3.0, -3.0, design.boardWidth + 4, design.boardHeight + 4)
    LaunchedEffect(canvas.size) {
        if (!fitted && canvas.size.width > 0f) { fitted = true; canvas.fit(area) }
    }
    val surround = if (dark) Color(0xFF15181B) else Color(0xFFD9DEDA)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Button(onAutoroute, enabled = !state.busy) {
                Icon(AppIcons.Route, null, Modifier.size(18.dp)); Text(stringResource(R.string.autoroute), Modifier.padding(start = 6.dp))
            }
            Design.LAYER_CHOICES.forEach { n ->
                FilterChip(design.copperLayers == n, { onEdit { DesignUseCases.withLayers(it, n) } },
                    { Text(if (n == 1) stringResource(R.string.layers_1) else stringResource(R.string.layers_n, n)) })
            }
            FilterChip(mode == ViewMode.REALISTIC, { mode = ViewMode.REALISTIC }, { Text(stringResource(R.string.realistic)) })
            FilterChip(mode == ViewMode.LAYOUT, { mode = ViewMode.LAYOUT }, { Text(stringResource(R.string.layout)) })
            FilterChip(showTop, { showTop = !showTop }, { Text(stringResource(R.string.top)) })
            FilterChip(showBottom, { showBottom = !showBottom }, { Text(stringResource(R.string.bottom)) })
            FilterChip(showSilk, { showSilk = !showSilk }, { Text(stringResource(R.string.silk)) })
            FilterChip(showRatsnest, { showRatsnest = !showRatsnest }, { Text(stringResource(R.string.ratsnest)) })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            EditorCanvas(
                canvas, Modifier.fillMaxSize().background(surround),
                onTap = { raw ->
                    selected = nearestRef(design, raw)
                },
                onDragStart = { raw ->
                    val ref = nearestRef(design, raw)
                    if (ref != null) { selected = ref; dragRef = ref; dragTo = design.layout.getValue(ref).at; true } else false
                },
                onDrag = { raw -> if (dragRef != null) dragTo = snap(raw, GridSize.G0635) },
                onDragEnd = { _ ->
                    val ref = dragRef; val to = dragTo
                    if (ref != null && to != null) onEdit { DesignUseCases.moveFootprint(it, ref, to) }
                    dragRef = null; dragTo = null
                },
            ) { ppm -> drawShapes(scene, Palette.DARK, ppm) }

            Column(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalIconButton({ canvas.fit(area) }) { Icon(AppIcons.Fit, stringResource(R.string.fit)) }
                FilledTonalIconButton({ canvas.zoomBy(1.4f) }) { Icon(AppIcons.Add, null) }
                FilledTonalIconButton({ canvas.zoomBy(1f / 1.4f) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
            }
            selected?.let { ref ->
                Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), shape = MaterialTheme.shapes.extraLarge,
                    tonalElevation = 6.dp, shadowElevation = 4.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(ref, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall)
                        IconButton({
                            onEdit { d ->
                                val e = d.layout[ref] ?: return@onEdit d
                                d.copy(layout = d.layout + (ref to e.copy(rotation = (e.rotation + 1) % 4)), traces = emptyList(), vias = emptyList())
                            }
                        }) { Icon(AppIcons.Rotate, stringResource(R.string.rotate)) }
                    }
                }
            }
        }
        // DRC status bar; tap to list the problems.
        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = state.violations.isNotEmpty()) { showDrc = !showDrc }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ok = state.violations.isEmpty()
                    Icon(if (ok) AppIcons.Check else AppIcons.Warning, null,
                        tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Text(
                        if (ok) stringResource(R.string.drc_clean) else stringResource(R.string.drc_count, state.violations.size),
                        Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelLarge,
                    )
                }
                if (showDrc) LazyColumn(Modifier.heightIn(max = 140.dp)) {
                    items(state.violations) {
                        Text("${it.type}: ${it.message}", Modifier.padding(horizontal = 16.dp, vertical = 3.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** Footprint whose centre is nearest to [p] (within 9 mm), or null. */
private fun nearestRef(design: Design, p: Point): String? =
    design.layout.entries.minByOrNull { it.value.at.distanceTo(p) }?.takeIf { it.value.at.distanceTo(p) < 9.0 }?.key
