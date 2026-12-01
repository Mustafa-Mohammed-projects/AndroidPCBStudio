package com.pcbstudio.presentation.ui.schematic

import android.graphics.Paint
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Component
import com.pcbstudio.domain.model.Point
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.schematic.GridSize
import com.pcbstudio.engine.schematic.Part
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.engine.schematic.snap
import com.pcbstudio.presentation.components.EditorCanvas
import com.pcbstudio.presentation.components.toOffset
import com.pcbstudio.presentation.ui.library.LibraryPanel
import java.util.Locale

private enum class Tool(val label: Int) {
    SELECT(R.string.select), WIRE(R.string.wire), COMPONENT(R.string.component),
    TEXT(R.string.net_label), MEASURE(R.string.measure),
}

private fun reference(c: Component) = when (c.category.name) {
    "RESISTOR" -> "R"; "CAPACITOR" -> "C"; "INDUCTOR" -> "L"; "DIODE" -> "D"; "TRANSISTOR" -> "Q"
    "CONNECTOR" -> "J"; "CRYSTAL" -> "Y"; "SWITCH" -> "SW"; "RELAY" -> "K"; "TRANSFORMER" -> "T"
    else -> "U"
}

private fun Schematic.hit(p: Point): Long? {
    val part = parts.minByOrNull { it.position.distanceTo(p) }?.takeIf { it.position.distanceTo(p) < 5.0 }
    return part?.id ?: wires.firstOrNull { it.segment.distanceTo(p) < 1.2 }?.id
        ?: labels.firstOrNull { it.position.distanceTo(p) < 2.0 }?.id
}

/**
 * Schematic editor. Select: tap to select, drag to move, long press to delete.
 * Wire: tap start then end points. Tablets show the library beside the canvas.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchematicEditorScreen(schematic: Schematic, onEdit: ((Schematic) -> Schematic) -> Unit) {
    var tool by rememberSaveable { mutableStateOf(Tool.SELECT) }
    var grid by rememberSaveable { mutableStateOf(GridSize.G254) }
    var picked by remember { mutableStateOf<Component?>(null) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var anchor by remember { mutableStateOf<Point?>(null) }
    var measure by remember { mutableStateOf<String?>(null) }
    var labelAt by remember { mutableStateOf<Point?>(null) }
    var showLibrary by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        Row {
            if (wide) LibraryPanel({ picked = it; tool = Tool.COMPONENT }, Modifier.width(300.dp).fillMaxHeight())
            Column(Modifier.weight(1f)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    GridSize.entries.forEach { g -> FilterChip(grid == g, { grid = g }, { Text("${g.mm} mm") }) }
                    val id = selected
                    TextButton({ if (id != null) onEdit { it.rotatePart(id) } }, enabled = schematic.parts.any { it.id == id }) {
                        Text(stringResource(R.string.rotate))
                    }
                    measure?.let { Text(it) }
                }
                EditorCanvas(
                    Modifier.weight(1f).fillMaxWidth(),
                    onTap = { raw ->
                        val p = snap(raw, grid)
                        when (tool) {
                            Tool.SELECT -> selected = schematic.hit(raw)
                            Tool.COMPONENT -> picked?.let { c -> onEdit { it.addPart(c.id, reference(c), p) } }
                            Tool.TEXT -> labelAt = p
                            Tool.WIRE, Tool.MEASURE -> {
                                val start = anchor
                                if (start == null) anchor = p else {
                                    if (tool == Tool.WIRE) onEdit { it.addWire(start, p) }
                                    else measure = String.format(Locale.US, "%.3f mm", start.distanceTo(p))
                                    anchor = null
                                }
                            }
                        }
                    },
                    onLongPress = { p -> schematic.hit(p)?.let { id -> onEdit { it.delete(id) }; selected = null } },
                    onDragEnd = { from, to ->
                        if (tool == Tool.SELECT) schematic.hit(from)?.let { id ->
                            if (schematic.parts.any { it.id == id }) onEdit { it.movePart(id, snap(to, grid)) }
                        }
                    },
                ) { ppm ->
                    val step = grid.mm.toFloat()
                    if (step * ppm > 8f) {
                        for (i in 0..(200 / step).toInt()) for (j in 0..(150 / step).toInt()) {
                            drawCircle(ink.copy(alpha = 0.2f), 1.2f / ppm, Offset(i * step, j * step))
                        }
                    }
                    schematic.wires.forEach {
                        drawLine(if (it.id == selected) accent else ink, it.segment.a.toOffset(), it.segment.b.toOffset(), 0.4f)
                    }
                    schematic.junctions().forEach { drawCircle(ink, 0.6f, it.toOffset()) }
                    schematic.parts.forEach { drawPart(it, if (it.id == selected) accent else ink) }
                    schematic.labels.forEach { label(it.name, it.position, accent.toArgb()) }
                    anchor?.let { drawCircle(accent, 0.8f, it.toOffset()) }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    Tool.entries.forEach { t ->
                        FilterChip(tool == t, {
                            tool = t; anchor = null
                            if (t == Tool.COMPONENT && !wide) showLibrary = true
                        }, { Text(stringResource(t.label)) })
                    }
                }
            }
        }
    }
    if (showLibrary) {
        ModalBottomSheet(onDismissRequest = { showLibrary = false }) {
            LibraryPanel({ picked = it; showLibrary = false }, Modifier.fillMaxHeight(0.85f))
        }
    }
    labelAt?.let { at ->
        var text by remember(at) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { labelAt = null },
            text = { OutlinedTextField(text, { text = it.take(32) }, label = { Text(stringResource(R.string.net_label)) }) },
            confirmButton = {
                TextButton({ if (text.isNotBlank()) onEdit { it.addLabel(at, text.trim()) }; labelAt = null }) { Text("OK") }
            })
    }
}

private fun DrawScope.label(text: String, at: Point, color: Int) = drawIntoCanvas {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 2f }
    it.nativeCanvas.drawText(text, at.x.toFloat(), at.y.toFloat() - 0.5f, paint)
}

private fun DrawScope.drawPart(part: Part, color: androidx.compose.ui.graphics.Color) {
    val symbol = ComponentLibrary.byId(part.componentId)?.symbol ?: return
    val odd = part.rotation % 2 != 0
    val w = (if (odd) symbol.height else symbol.width).toFloat()
    val h = (if (odd) symbol.width else symbol.height).toFloat()
    drawRect(color, part.position.toOffset() - Offset(w / 2, h / 2), Size(w, h), style = Stroke(0.3f))
    symbol.pins.forEach { pin ->
        val end = part.position + pin.offset.rotate(part.rotation)
        val inner = Point(pin.offset.x.coerceIn(-symbol.width / 2, symbol.width / 2), pin.offset.y)
        drawLine(color, (part.position + inner.rotate(part.rotation)).toOffset(), end.toOffset(), 0.3f)
        drawCircle(color, 0.35f, end.toOffset())
        label(pin.name, end, color.toArgb())
    }
    label(part.ref, part.position, color.toArgb())
}
