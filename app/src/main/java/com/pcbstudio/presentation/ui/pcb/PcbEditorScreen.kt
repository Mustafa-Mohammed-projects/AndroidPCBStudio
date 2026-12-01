package com.pcbstudio.presentation.ui.pcb

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.schematic.GridSize
import com.pcbstudio.engine.schematic.snap
import com.pcbstudio.presentation.components.EditorCanvas
import com.pcbstudio.presentation.components.toOffset
import com.pcbstudio.presentation.ui.project.EditorState

private val TopCopper = Color(0xFFD9534F)
private val BottomCopper = Color(0xFF4A90D9)

/** PCB view: drag footprints, autoroute, toggle layers and read live DRC results. */
@Composable
fun PcbEditorScreen(state: EditorState, onEdit: ((Design) -> Design) -> Unit, onAutoroute: () -> Unit) {
    var showTop by rememberSaveable { mutableStateOf(true) }
    var showBottom by rememberSaveable { mutableStateOf(true) }
    val board = state.board ?: return
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Button(onAutoroute, enabled = !state.busy) { Text(stringResource(R.string.autoroute)) }
            FilterChip(showTop, { showTop = !showTop }, { Text("Top") })
            FilterChip(showBottom, { showBottom = !showBottom }, { Text("Bottom") })
            Text("DRC: ${state.violations.size}")
        }
        EditorCanvas(
            Modifier.weight(1f).fillMaxWidth(),
            onDragEnd = { from, to ->
                val hit = state.design.layout.entries.minByOrNull { it.value.at.distanceTo(from) }
                if (hit != null && hit.value.at.distanceTo(from) < 8.0) {
                    onEdit { DesignUseCases.moveFootprint(it, hit.key, snap(to, GridSize.G0635)) }
                }
            },
        ) { _ ->
            drawRect(Color(0xFF0B4D2C), Offset.Zero, Size(board.width.toFloat(), board.height.toFloat()))
            fun visible(layer: Int) = if (layer == 0) showTop else showBottom
            board.traces.filter { visible(it.layer) }.sortedByDescending { it.layer }.forEach {
                drawLine(if (it.layer == 0) TopCopper else BottomCopper, it.segment.a.toOffset(), it.segment.b.toOffset(),
                    it.width.toFloat(), StrokeCap.Round)
            }
            board.pads.filter { it.isThroughHole || visible(it.layer) }.forEach {
                drawCircle(Color(0xFFD4AF37), (it.diameter / 2).toFloat(), it.center.toOffset())
                if (it.isThroughHole) drawCircle(Color.Black, (it.drill / 2).toFloat(), it.center.toOffset())
            }
            board.vias.forEach {
                drawCircle(Color.LightGray, (it.diameter / 2).toFloat(), it.center.toOffset())
                drawCircle(Color.Black, (it.drill / 2).toFloat(), it.center.toOffset())
            }
            state.violations.forEach { drawCircle(Color.Yellow.copy(alpha = 0.5f), 0.9f, it.at.toOffset()) }
        }
        LazyColumn(Modifier.heightIn(max = 120.dp)) {
            items(state.violations) { Text("${it.type}: ${it.message}") }
        }
    }
}
