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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.pcbstudio.domain.model.Hole
import com.pcbstudio.domain.usecase.AdvancedRouting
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.pcbstudio.domain.model.Outlines
import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.graphics.CircleShape
import com.pcbstudio.domain.graphics.LineShape
import com.pcbstudio.domain.graphics.argb
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.domain.usecase.RoutingUseCases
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
 * PCB view. Tools: move footprints, draw traces by hand (drag between pads or traces), place vias, erase.
 * REALISTIC shows the finished board (mask colour from settings, silkscreen, component bodies);
 * LAYOUT is the editing view with layer colours. Drag a footprint to move it, tap to select, rotate with the button.
 */
@Composable
fun PcbEditorScreen(
    state: EditorState,
    settings: AppSettings,
    canvas: CanvasState,
    onEdit: ((Design) -> Design) -> Unit,
    onAutoroute: (Boolean) -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(ViewMode.REALISTIC) }
    var showTop by rememberSaveable { mutableStateOf(true) }
    var showBottom by rememberSaveable { mutableStateOf(true) }
    var showRatsnest by rememberSaveable { mutableStateOf(true) }
    var showSilk by rememberSaveable { mutableStateOf(true) }
    var showDrc by rememberSaveable { mutableStateOf(false) }
    var tool by rememberSaveable { mutableStateOf(PcbTool.MOVE) }
    var activeLayer by rememberSaveable { mutableStateOf(0) }
    var keepManual by rememberSaveable { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showSetup by remember { mutableStateOf(false) }
    var selectedTrace by remember { mutableIntStateOf(-1) }
    var wholeNet by remember { mutableStateOf(false) }
    var dragVertex by remember { mutableIntStateOf(-1) }
    var outlineDraft by remember { mutableStateOf<List<Point>?>(null) }
    var shove by rememberSaveable { mutableStateOf(false) }
    var holePreset by rememberSaveable { mutableIntStateOf(2) }
    var holePlated by rememberSaveable { mutableStateOf(false) }
    var tuning by remember { mutableStateOf(false) }
    var traceFrom by remember { mutableStateOf<Point?>(null) }
    var traceTo by remember { mutableStateOf<Point?>(null) }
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
    // Layers the user may draw on; a single-sided board only has its bottom layer.
    val usableLayers = if (design.copperLayers == 1) listOf(design.boardLayers - 1) else (0 until design.boardLayers).toList()
    val layer = if (activeLayer in usableLayers) activeLayer else usableLayers.first()
    val topName = stringResource(R.string.top); val bottomName = stringResource(R.string.bottom)
    fun layerName(l: Int) = when (l) { 0 -> topName; design.boardLayers - 1 -> bottomName; else -> "In$l" }
    val noNet = stringResource(R.string.err_no_net); val shortMsg = stringResource(R.string.err_short)
    val wrongLayer = stringResource(R.string.err_wrong_layer); val singleSided = stringResource(R.string.err_single_sided)
    val tooShort = stringResource(R.string.err_too_short); val clearanceWarn = stringResource(R.string.warn_clearance)
    val badHole = stringResource(R.string.err_bad_hole); val badSize = stringResource(R.string.err_bad_size)
    val noRoom = stringResource(R.string.err_no_room); val alreadyLong = stringResource(R.string.err_already_long)
    val notChain = stringResource(R.string.err_not_chain); val shoveBlocked = stringResource(R.string.err_shove_blocked)
    fun describe(code: String?, warning: String?): String? = when (code) {
        RoutingUseCases.NO_NET -> noNet; RoutingUseCases.SHORT -> shortMsg; RoutingUseCases.WRONG_LAYER -> wrongLayer
        RoutingUseCases.SINGLE_SIDED -> singleSided; RoutingUseCases.TOO_SHORT -> tooShort
        RoutingUseCases.BAD_HOLE -> badHole; RoutingUseCases.BAD_SIZE -> badSize
        RoutingUseCases.NO_ROOM -> noRoom; RoutingUseCases.ALREADY_LONG -> alreadyLong
        RoutingUseCases.NOT_A_CHAIN -> notChain; RoutingUseCases.SHOVE_BLOCKED -> shoveBlocked
        else -> if (warning == "clearance") clearanceWarn else null
    }
    val badOutline = stringResource(R.string.err_bad_outline)
    fun commitOutline(pts: List<Point>) {
        val r = RoutingUseCases.setOutline(design, pts)
        notice = if (r.ok) null else badOutline
        if (r.ok) onEdit { r.design }
    }
    val area = Bounds(-3.0, -3.0, design.boardWidth + 4, design.boardHeight + 4)
    LaunchedEffect(design.boardWidth, design.boardHeight) {
        if (canvas.size.width > 0f) canvas.fit(area)
    }
    if (selectedTrace >= design.traces.size) selectedTrace = -1
    LaunchedEffect(canvas.size) {
        if (!fitted && canvas.size.width > 0f) { fitted = true; canvas.fit(area) }
    }
    val surround = if (dark) Color(0xFF15181B) else Color(0xFFD9DEDA)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Button({ onAutoroute(keepManual) }, enabled = !state.busy) {
                Icon(AppIcons.Route, null, Modifier.size(18.dp)); Text(stringResource(R.string.autoroute), Modifier.padding(start = 6.dp))
            }
            FilterChip(keepManual, { keepManual = !keepManual }, { Text(stringResource(R.string.keep_manual)) })
            FilledTonalIconButton({ showSetup = true }) { Icon(AppIcons.Settings, stringResource(R.string.board_setup)) }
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
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            PcbTool.entries.forEach { t ->
                FilterChip(tool == t, { tool = t; notice = null; traceFrom = null; traceTo = null; selectedTrace = -1; outlineDraft = null }, { Text(stringResource(t.label)) })
            }
            if (tool == PcbTool.TRACE || tool == PcbTool.VIA) usableLayers.forEach { l ->
                FilterChip(layer == l, { activeLayer = l }, { Text(layerName(l)) })
            }
            if (tool == PcbTool.TRACE) FilterChip(shove, { shove = !shove }, { Text(stringResource(R.string.shove)) })
            if (tool == PcbTool.HOLE) {
                Hole.PRESETS.forEachIndexed { i, (label, _) -> FilterChip(holePreset == i, { holePreset = i }, { Text(label) }) }
                FilterChip(holePlated, { holePlated = !holePlated }, { Text(stringResource(R.string.hole_plated)) })
                Button({
                    val d = Hole.PRESETS[holePreset].second
                    val r = RoutingUseCases.cornerHoles(design, d, if (holePlated) d + 2.8 else 0.0)
                    notice = describe(r.error, r.warning)
                    if (r.ok) onEdit { r.design }
                }) { Text(stringResource(R.string.hole_corners)) }
            }
        }
        if (tool == PcbTool.SHAPE) {
            Text(stringResource(R.string.shape_hint), Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            EditorCanvas(
                canvas, Modifier.fillMaxSize().background(surround),
                onTap = { raw ->
                    when (tool) {
                        PcbTool.MOVE -> {
                            val ref = nearestRef(design, raw)
                            selected = ref
                            selectedTrace = if (ref == null) RoutingUseCases.traceAt(design, raw) else -1
                        }
                        PcbTool.SHAPE -> {
                            val pts = RoutingUseCases.editableOutline(design)
                            val v = Outlines.vertexAt(pts, raw)
                            if (v >= 0) commitOutline(Outlines.removeVertex(pts, v))
                            else if (Outlines.signedEdgeDistance(pts, raw).let { kotlin.math.abs(it) <= 3.0 }) commitOutline(Outlines.insertVertex(pts, raw))
                        }
                        PcbTool.VIA -> {
                            val r = RoutingUseCases.addVia(design, raw, layer)
                            notice = describe(r.error, r.warning)
                            if (r.ok) onEdit { r.design }
                        }
                        PcbTool.ERASE -> onEdit { RoutingUseCases.deleteAt(it, raw) }
                        PcbTool.TRACE -> Unit
                        PcbTool.HOLE -> {
                            val existing = RoutingUseCases.holeAt(design, raw)
                            if (existing >= 0) onEdit { RoutingUseCases.removeHole(it, existing) }
                            else {
                                val d = Hole.PRESETS[holePreset].second
                                val r = RoutingUseCases.addHole(design, snap(raw, GridSize.G0635), d, if (holePlated) d + 2.8 else 0.0)
                                notice = describe(r.error, r.warning)
                                if (r.ok) onEdit { r.design }
                            }
                        }
                    }
                },
                onDragStart = { raw ->
                    when (tool) {
                        PcbTool.MOVE -> {
                            val ref = nearestRef(design, raw)
                            if (ref != null) { selected = ref; dragRef = ref; dragTo = design.layout.getValue(ref).at; true } else false
                        }
                        PcbTool.TRACE -> { traceFrom = raw; traceTo = raw; notice = null; true }
                        PcbTool.SHAPE -> {
                            val pts = RoutingUseCases.editableOutline(design)
                            val v = Outlines.vertexAt(pts, raw)
                            if (v >= 0) { dragVertex = v; outlineDraft = pts; true } else false
                        }
                        else -> false
                    }
                },
                onDrag = { raw ->
                    when (tool) {
                        PcbTool.MOVE -> if (dragRef != null) dragTo = snap(raw, GridSize.G0635)
                        PcbTool.TRACE -> traceTo = raw
                        PcbTool.SHAPE -> outlineDraft?.let { draft ->
                            val q = snap(raw, GridSize.G0635).let { Point(it.x.coerceIn(0.0, 500.0), it.y.coerceIn(0.0, 500.0)) }
                            if (dragVertex >= 0) outlineDraft = Outlines.moveVertex(draft, dragVertex, q)
                        }
                        else -> Unit
                    }
                },
                onDragEnd = { _ ->
                    when (tool) {
                        PcbTool.MOVE -> {
                            val ref = dragRef; val to = dragTo
                            if (ref != null && to != null) onEdit { DesignUseCases.moveFootprint(it, ref, to) }
                            dragRef = null; dragTo = null
                        }
                        PcbTool.TRACE -> {
                            val a = traceFrom; val b = traceTo
                            if (a != null && b != null) {
                                val r = if (shove) AdvancedRouting.addTraceShove(design, a, b, layer) else RoutingUseCases.addTrace(design, a, b, layer)
                                notice = describe(r.error, r.warning)
                                if (r.ok) onEdit { r.design }
                            }
                            traceFrom = null; traceTo = null
                        }
                        PcbTool.SHAPE -> {
                            outlineDraft?.let { commitOutline(it) }
                            outlineDraft = null; dragVertex = -1
                        }
                        else -> Unit
                    }
                },
            ) { ppm ->
                drawShapes(scene, Palette.DARK, ppm)
                val sel = design.traces.getOrNull(selectedTrace)
                if (sel != null) {
                    drawShapes(design.traces.filter { wholeNet && it.net == sel.net || it === sel }
                        .map { LineShape(it.segment.a, it.segment.b, it.width + 0.5, argb(0xFFEB3B, 150)) }, Palette.DARK, ppm)
                }
                if (tool == PcbTool.SHAPE) {
                    val pts = outlineDraft ?: RoutingUseCases.editableOutline(design)
                    val edges = pts.indices.map { LineShape(pts[it], pts[(it + 1) % pts.size], 0.35, argb(0xFFB300, 255)) }
                    val handles = pts.map { CircleShape(it, 1.3, argb(0xFFFFFF, 255), argb(0xFFB300, 255), 0.35) }
                    drawShapes(edges + handles, Palette.DARK, ppm)
                }
                // Live preview of the trace being drawn, snapped to the pad or trace it would join.
                val a = traceFrom; val b = traceTo
                if (tool == PcbTool.TRACE && a != null && b != null && board != null) {
                    val pa = RoutingUseCases.anchorAt(board, a, layer).at
                    val pb = RoutingUseCases.anchorAt(board, b, layer).at
                    val width = board.rules.traceWidth
                    drawShapes(RoutingUseCases.route(pa, pb).zipWithNext().map { (p, q) ->
                        LineShape(p, q, width, argb(0xFFB300, 230))
                    }, Palette.DARK, ppm)
                }
            }
            val styled = design.traces.getOrNull(selectedTrace)
            if (tool == PcbTool.MOVE && styled != null) {
                val idx = selectedTrace
                TraceStyleBar(
                    styled, wholeNet, { wholeNet = it },
                    onWidth = { w ->
                        notice = describe(null, RoutingUseCases.styleTrace(design, idx, width = w, wholeNet = wholeNet).warning)
                        onEdit { RoutingUseCases.styleTrace(it, idx, width = w, wholeNet = wholeNet).design }
                    },
                    onColor = { c -> onEdit { RoutingUseCases.styleTrace(it, idx, color = c, clearColor = c == null, wholeNet = wholeNet).design } },
                    onDelete = { onEdit { d -> d.copy(traces = d.traces.filterIndexed { i, _ -> i != idx }) }; selectedTrace = -1 },
                    onClose = { selectedTrace = -1 },
                    lengthMm = AdvancedRouting.netLength(design, styled.net),
                    onTune = { tuning = true },
                    onPartner = {
                        val r = AdvancedRouting.addPartner(design, styled.net, partnerName(design, styled.net), styled.layer)
                        notice = describe(r.error, r.warning)
                        if (r.ok) onEdit { r.design }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            if (tuning) styled?.let { t ->
                var target by remember(t.net) { mutableStateOf(String.format(java.util.Locale.US, "%.1f", AdvancedRouting.netLength(design, t.net) + 5)) }
                AlertDialog(
                    onDismissRequest = { tuning = false },
                    title = { Text(stringResource(R.string.tune_length) + " · " + t.net) },
                    text = {
                        Column {
                            Text(stringResource(R.string.net_length, String.format(java.util.Locale.US, "%.2f", AdvancedRouting.netLength(design, t.net))))
                            OutlinedTextField(target, { target = it }, Modifier.padding(top = 8.dp), singleLine = true,
                                label = { Text(stringResource(R.string.target_mm)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        }
                    },
                    confirmButton = {
                        TextButton({
                            val r = AdvancedRouting.tuneLength(design, t.net, target.replace(',', '.').toDoubleOrNull() ?: Double.NaN)
                            notice = describe(r.error, r.warning)
                            if (r.ok) { onEdit { r.design }; selectedTrace = -1 }
                            tuning = false
                        }) { Text(stringResource(R.string.apply)) }
                    },
                    dismissButton = { TextButton({ tuning = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
            notice?.let {
                Surface(Modifier.align(Alignment.TopStart).padding(8.dp), shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer, tonalElevation = 3.dp) {
                    Text(it, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }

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
                        IconButton({ onEdit { DesignUseCases.rotateFootprint(it, ref) } }) { Icon(AppIcons.Rotate, stringResource(R.string.rotate)) }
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
    if (showSetup) BoardSetupDialog(design, onEdit, usableLayers, ::layerName) { showSetup = false }
}

/** Tools of the PCB tab. */
private enum class PcbTool(val label: Int) {
    MOVE(R.string.tool_move), TRACE(R.string.tool_trace), VIA(R.string.tool_via), ERASE(R.string.tool_erase), SHAPE(R.string.tool_shape), HOLE(R.string.tool_hole),
}

/** Footprint whose centre is nearest to [p] (within 9 mm), or null. */
private fun nearestRef(design: Design, p: Point): String? =
    design.layout.entries.minByOrNull { it.value.at.distanceTo(p) }?.takeIf { it.value.at.distanceTo(p) < 9.0 }?.key

/** Name for a differential partner: P becomes N, + becomes -, otherwise "<net>_B" (made unique). */
private fun partnerName(design: Design, net: String): String {
    val base = when {
        net.endsWith("+") -> net.dropLast(1) + "-"
        net.endsWith("P") && net.length > 1 -> net.dropLast(1) + "N"
        net.endsWith("_P") -> net.dropLast(2) + "_N"
        else -> net + "_B"
    }
    var name = base; var i = 2
    while (design.traces.any { it.net == name }) name = base + i++
    return name
}
