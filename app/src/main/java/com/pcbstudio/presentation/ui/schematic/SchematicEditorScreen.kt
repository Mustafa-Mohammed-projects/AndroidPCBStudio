package com.pcbstudio.presentation.ui.schematic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.data.settings.AppSettings
import com.pcbstudio.domain.graphics.Bounds
import com.pcbstudio.domain.graphics.LineShape
import com.pcbstudio.domain.graphics.Palette
import com.pcbstudio.domain.graphics.Role
import com.pcbstudio.domain.graphics.boundsOf
import com.pcbstudio.domain.model.Component
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.render2d.SchematicScene
import com.pcbstudio.engine.schematic.GridSize
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.engine.schematic.snap
import com.pcbstudio.presentation.components.CanvasState
import com.pcbstudio.presentation.components.EditorCanvas
import com.pcbstudio.presentation.components.argbColor
import com.pcbstudio.presentation.components.drawShapes
import com.pcbstudio.presentation.components.toOffset
import com.pcbstudio.presentation.icons.AppIcons
import com.pcbstudio.presentation.ui.library.LibraryPanel
import com.pcbstudio.presentation.ui.library.SymbolPreview
import java.util.Locale

private enum class Tool(val label: Int, val icon: ImageVector) {
    SELECT(R.string.select, AppIcons.Select), WIRE(R.string.wire, AppIcons.Wire), COMPONENT(R.string.component, AppIcons.Chip),
    TEXT(R.string.net_label, AppIcons.Text), MEASURE(R.string.measure, AppIcons.Ruler),
}

/**
 * Schematic editor with Proteus-style symbols.
 * Select: tap, drag a part (its wires follow), long-press deletes. Wire: drag between pins/points, the route is
 * orthogonal with an elbow. Component: tap to place. Tablets show the library beside the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchematicEditorScreen(
    design: Design,
    settings: AppSettings,
    palette: Palette,
    canvas: CanvasState,
    onEditSchematic: ((Schematic) -> Schematic) -> Unit,
    onMovePart: (Long, Point) -> Unit,
) {
    val schematic = design.schematic
    var tool by rememberSaveable { mutableStateOf(Tool.SELECT) }
    var grid by rememberSaveable { mutableStateOf(GridSize.G254) }
    var verticalFirst by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Component?>(null) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var wireStart by remember { mutableStateOf<Point?>(null) }
    var wireEnd by remember { mutableStateOf<Point?>(null) }
    var dragPart by remember { mutableStateOf<Long?>(null) }
    var dragGrab by remember { mutableStateOf(Point(0.0, 0.0)) }
    var dragTo by remember { mutableStateOf<Point?>(null) }
    var measure by remember { mutableStateOf<String?>(null) }
    var labelAt by remember { mutableStateOf<Point?>(null) }
    var showLibrary by remember { mutableStateOf(false) }
    var fitted by remember { mutableStateOf(false) }

    // While a part is dragged the sheet is previewed with the moved part and stretched wires.
    val shown = remember(design, dragPart, dragTo) {
        val id = dragPart; val to = dragTo
        if (id != null && to != null) DesignUseCases.movePartWithWires(design, id, to).schematic else schematic
    }
    val scene = remember(shown, selected) { SchematicScene.build(shown, ComponentLibrary::byId, selected) }

    LaunchedEffect(canvas.size) {
        if (!fitted && canvas.size.width > 0f) {
            fitted = true
            canvas.fit(if (scene.isEmpty()) Bounds(0.0, 0.0, 160.0, 100.0) else boundsOf(scene).expand(8.0))
        }
    }

    fun pickAt(raw: Point): Long? = SchematicScene.hit(schematic, raw, ComponentLibrary::byId)
    fun isPart(id: Long?) = id != null && schematic.parts.any { it.id == id }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                LibraryPanel(palette, { picked = it; tool = Tool.COMPONENT }, Modifier.width(320.dp).fillMaxHeight())
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    EditorCanvas(
                        canvas,
                        Modifier.fillMaxSize().background(argbColor(palette.background)),
                        onTap = { raw ->
                            when (tool) {
                                Tool.SELECT -> selected = pickAt(raw)
                                Tool.COMPONENT -> {
                                    val c = picked
                                    if (c == null) { if (!wide) showLibrary = true }
                                    else onEditSchematic { it.addPart(c.id, c.refPrefix, snap(raw, GridSize.G254)) }
                                }
                                Tool.TEXT -> labelAt = snap(raw, grid)
                                Tool.WIRE -> {
                                    val p = DesignUseCases.snapToPinOrGrid(design, raw, grid)
                                    val s = wireStart
                                    if (s == null) wireStart = p else {
                                        onEditSchematic { it.addRoute(s, p, verticalFirst) }
                                        wireStart = null
                                    }
                                }
                                Tool.MEASURE -> measure = null
                            }
                        },
                        onLongPress = { raw ->
                            pickAt(raw)?.let { id -> onEditSchematic { it.delete(id) }; selected = null }
                        },
                        onDragStart = { raw ->
                            when (tool) {
                                Tool.SELECT -> {
                                    val id = pickAt(raw)
                                    val part = schematic.parts.firstOrNull { it.id == id }
                                    if (part != null) {
                                        selected = id; dragPart = id; dragGrab = part.position - raw; dragTo = part.position; true
                                    } else false
                                }
                                Tool.WIRE -> {
                                    val p = DesignUseCases.snapToPinOrGrid(design, raw, grid)
                                    wireStart = p; wireEnd = p; true
                                }
                                Tool.MEASURE -> { wireStart = snap(raw, grid); wireEnd = wireStart; true }
                                else -> false
                            }
                        },
                        onDrag = { raw ->
                            when (tool) {
                                Tool.SELECT -> { if (dragPart != null) dragTo = snap(raw + dragGrab, GridSize.G254) }
                                Tool.WIRE -> wireEnd = DesignUseCases.snapToPinOrGrid(design, raw, grid)
                                Tool.MEASURE -> {
                                    val s = wireStart
                                    wireEnd = snap(raw, grid)
                                    if (s != null) measure = String.format(Locale.US, "%.2f mm", s.distanceTo(wireEnd!!))
                                }
                                else -> Unit
                            }
                        },
                        onDragEnd = { _ ->
                            when (tool) {
                                Tool.SELECT -> {
                                    val id = dragPart; val to = dragTo
                                    if (id != null && to != null) onMovePart(id, to)
                                    dragPart = null; dragTo = null
                                }
                                Tool.WIRE -> {
                                    val s = wireStart; val e = wireEnd
                                    if (s != null && e != null && s != e) onEditSchematic { it.addRoute(s, e, verticalFirst) }
                                    wireStart = null; wireEnd = null
                                }
                                else -> { wireStart = null; wireEnd = null }
                            }
                        },
                    ) { ppm ->
                        // Grid dots, drawn only inside the visible area.
                        if (settings.showGrid) {
                            val step = GridSize.G254.mm.toFloat()
                            if (step * ppm >= 9f) {
                                val tl = canvas.world(Offset.Zero)
                                val br = canvas.world(Offset(canvas.size.width, canvas.size.height))
                                val dot = argbColor(palette.text).copy(alpha = 0.22f)
                                var x = kotlin.math.floor(tl.x / step).toFloat() * step
                                while (x <= br.x) {
                                    var y = kotlin.math.floor(tl.y / step).toFloat() * step
                                    while (y <= br.y) { drawCircle(dot, 1.1f / ppm, Offset(x, y)); y += step }
                                    x += step
                                }
                            }
                        }
                        drawShapes(scene, palette, ppm)
                        // Live wire / measurement preview.
                        val s = wireStart; val e = wireEnd
                        if (s != null && e != null) {
                            if (tool == Tool.WIRE) {
                                val preview = Schematic().addRoute(s, e, verticalFirst).wires.map {
                                    LineShape(it.segment.a, it.segment.b, 0.3, Role.ACCENT)
                                }
                                drawShapes(preview, palette, ppm)
                            } else drawShapes(listOf(LineShape(s, e, 0.25, Role.ACCENT)), palette, ppm)
                            drawCircle(argbColor(palette.accent), 0.9f, e.toOffset())
                        } else if (s != null) drawCircle(argbColor(palette.accent), 0.9f, s.toOffset())
                    }

                    // Hint pill.
                    val hint = when (tool) {
                        Tool.SELECT -> stringResource(R.string.tool_hint_select)
                        Tool.WIRE -> if (wireStart != null && wireEnd == null) stringResource(R.string.tool_hint_wire) else stringResource(R.string.tool_hint_wire)
                        Tool.COMPONENT -> picked?.let { stringResource(R.string.tool_hint_component, it.name) } ?: stringResource(R.string.pick_component)
                        Tool.TEXT -> stringResource(R.string.tool_hint_text)
                        Tool.MEASURE -> measure ?: stringResource(R.string.tool_hint_measure)
                    }
                    Surface(
                        Modifier.align(Alignment.TopCenter).padding(top = 10.dp, start = 12.dp, end = 64.dp),
                        shape = MaterialTheme.shapes.large, tonalElevation = 3.dp, shadowElevation = 2.dp,
                    ) { Text(hint, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium) }

                    // View controls.
                    Column(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalIconButton({ canvas.fit(if (scene.isEmpty()) Bounds(0.0, 0.0, 160.0, 100.0) else boundsOf(scene).expand(8.0)) }) {
                            Icon(AppIcons.Fit, stringResource(R.string.fit))
                        }
                        FilledTonalIconButton({ canvas.zoomBy(1.4f) }) { Icon(AppIcons.Add, null) }
                        FilledTonalIconButton({ canvas.zoomBy(1f / 1.4f) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
                    }

                    // Selection actions.
                    val sel = selected
                    if (sel != null) {
                        Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), shape = MaterialTheme.shapes.extraLarge,
                            tonalElevation = 6.dp, shadowElevation = 4.dp) {
                            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                schematic.parts.firstOrNull { it.id == sel }?.let { part ->
                                    Text(part.ref, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall)
                                    IconButton({ onEditSchematic { it.rotatePart(sel) } }) { Icon(AppIcons.Rotate, stringResource(R.string.rotate)) }
                                }
                                IconButton({ onEditSchematic { it.delete(sel) }; selected = null }) { Icon(AppIcons.Delete, stringResource(R.string.delete)) }
                            }
                        }
                    }
                }

                // Options row for the active tool.
                if (tool == Tool.WIRE || tool == Tool.TEXT || tool == Tool.COMPONENT) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        GridSize.entries.forEach { g -> FilterChip(grid == g, { grid = g }, { Text("${g.mm} mm") }) }
                        if (tool == Tool.WIRE) {
                            FilterChip(verticalFirst, { verticalFirst = !verticalFirst }, { Text(if (verticalFirst) "↕ → ↔" else "↔ → ↕") },
                                leadingIcon = { Icon(AppIcons.Route, null, Modifier.size(18.dp)) })
                        }
                        if (tool == Tool.COMPONENT) picked?.let { c ->
                            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.clip(MaterialTheme.shapes.large).clickable { if (!wide) showLibrary = true }) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    SymbolPreview(c, palette, Modifier.size(40.dp, 30.dp))
                                    Text(c.name, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                // Tool bar.
                Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Tool.entries.forEach { t ->
                            val active = tool == t
                            Column(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                                    .background(if (active) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable {
                                        tool = t; wireStart = null; wireEnd = null; measure = null
                                        if (t == Tool.COMPONENT && !wide && picked == null) showLibrary = true
                                    }.padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(t.icon, null, tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(stringResource(t.label), style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLibrary) {
        ModalBottomSheet(onDismissRequest = { showLibrary = false }) {
            LibraryPanel(palette, { picked = it; tool = Tool.COMPONENT; showLibrary = false }, Modifier.fillMaxHeight(0.85f))
        }
    }
    labelAt?.let { at ->
        var text by remember(at) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { labelAt = null },
            text = { OutlinedTextField(text, { text = it.take(32) }, singleLine = true, label = { Text(stringResource(R.string.net_label)) }) },
            confirmButton = {
                TextButton({ if (text.isNotBlank()) onEditSchematic { it.addLabel(at, text.trim()) }; labelAt = null }) { Text("OK") }
            },
            dismissButton = { TextButton({ labelAt = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
