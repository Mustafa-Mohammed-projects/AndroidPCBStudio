package com.pcbstudio.presentation.ui.simulator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Design
import com.pcbstudio.engine.spice.Netlist
import com.pcbstudio.engine.spice.Sample
import com.pcbstudio.engine.spice.SimulationException
import com.pcbstudio.engine.spice.SpiceNetlist
import com.pcbstudio.engine.spice.SpiceSimulator
import com.pcbstudio.engine.spice.WaveStats
import com.pcbstudio.engine.spice.Waveform
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private val TRACE_COLORS = listOf(0xFF42A5F5, 0xFFFFA726, 0xFF66BB6A, 0xFFEF5350, 0xFFAB47BC, 0xFF26C6DA)
private val SPANS = listOf(0.001, 0.01, 0.1, 1.0)

/** Engineering notation: 4.7 k, 120 m, 1.5 µ. */
private fun eng(v: Double, unit: String): String {
    if (v == 0.0 || !v.isFinite()) return String.format(Locale.US, "0 %s", unit)
    val exp = (kotlin.math.floor(log10(abs(v)) / 3).toInt()).coerceIn(-4, 4)
    val prefix = listOf("p", "n", "µ", "m", "", "k", "M", "G", "T")[exp + 4]
    return String.format(Locale.US, "%.3g %s%s", v / 10.0.pow(exp * 3), prefix, unit)
}

private sealed interface Run {
    data object Idle : Run
    data class Done(val samples: List<Sample>) : Run
    data class Failed(val message: String) : Run
}

/**
 * Virtual oscilloscope driven by the schematic. Parts with a SPICE model (R, C, L, diodes, batteries, test sources)
 * are simulated; others are listed as skipped. Tap or drag on the plot to read values at a time.
 */
@Composable
fun SimulatorScreen(design: Design) {
    val netlist: Netlist = remember(design.schematic) { SpiceNetlist.build(design) }
    var spanChoice by rememberSaveable { mutableIntStateOf(-1) }   // -1 = automatic from the sources
    val stop = if (spanChoice in SPANS.indices) SPANS[spanChoice] else netlist.suggestedStop
    var hidden by rememberSaveable { mutableStateOf(setOf<String>()) }
    var cursor by remember { mutableFloatStateOf(-1f) }

    val run by produceState<Run>(Run.Idle, netlist, stop) {
        value = if (netlist.elements.isEmpty() || netlist.problems.isNotEmpty()) Run.Idle else withContext(Dispatchers.Default) {
            try {
                Run.Done(SpiceSimulator(netlist.elements).transient(stop, stop / 1000.0) { !isActive })
            } catch (e: SimulationException) {
                Run.Failed(e.message ?: "")
            } catch (e: IllegalArgumentException) {
                Run.Failed(e.message ?: "")
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        if (netlist.elements.isEmpty()) {
            Text(stringResource(R.string.sim_empty), style = MaterialTheme.typography.bodyLarge)
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.sim_span), style = MaterialTheme.typography.labelLarge)
            FilterChip(spanChoice == -1, { spanChoice = -1 }, { Text(stringResource(R.string.sim_auto)) })
            SPANS.forEachIndexed { i, t -> FilterChip(spanChoice == i, { spanChoice = i }, { Text(eng(t, "s")) }) }
        }
        val nodes = netlist.nodes
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            nodes.forEachIndexed { i, n ->
                val color = Color(TRACE_COLORS[i % TRACE_COLORS.size])
                FilterChip(n !in hidden, { hidden = if (n in hidden) hidden - n else hidden + n }, { Text(n) },
                    leadingIcon = { Box(Modifier.size(12.dp).background(color)) })
            }
        }
        val visible = nodes.filter { it !in hidden }
        when (val r = run) {
            is Run.Failed -> Text(stringResource(R.string.sim_failed, r.message), color = MaterialTheme.colorScheme.error)
            Run.Idle -> if (netlist.problems.isNotEmpty()) {
                Text(stringResource(R.string.sim_problems, netlist.problems.joinToString("; ")), color = MaterialTheme.colorScheme.error)
            }
            is Run.Done -> Plot(r.samples, nodes, visible, stop, cursor) { cursor = it }
        }
        (run as? Run.Done)?.let { r ->
            val first = visible.firstOrNull()
            if (first != null) Stats(first, Waveform.stats(r.samples, first))
        }
        if (netlist.skipped.isNotEmpty()) {
            Text(stringResource(R.string.sim_skipped, netlist.skipped.joinToString(", ")), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(R.string.sim_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Plot(samples: List<Sample>, nodes: List<String>, visible: List<String>, stop: Double, cursor: Float, onCursor: (Float) -> Unit) {
    if (samples.size < 2 || visible.isEmpty()) return
    var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
    for (s in samples) for (n in visible) { val v = s.volts[n] ?: 0.0; if (v < lo) lo = v; if (v > hi) hi = v }
    if (hi - lo < 1e-6) { lo -= 0.5; hi += 0.5 }
    val pad = (hi - lo) * 0.1
    lo -= pad; hi += pad
    val grid = MaterialTheme.colorScheme.outlineVariant
    val axis = MaterialTheme.colorScheme.outline
    val cursorColor = MaterialTheme.colorScheme.onSurface
    val last = samples.last().time

    Surface(shape = MaterialTheme.shapes.large, tonalElevation = 2.dp) {
        Column(Modifier.padding(8.dp)) {
            Box {
                Canvas(
                    Modifier.fillMaxWidth().height(280.dp)
                        .pointerInput(samples) { detectTapGestures { o -> onCursor((o.x / size.width).coerceIn(0f, 1f)) } }
                        .pointerInput(samples) { detectDragGestures { change, _ -> onCursor((change.position.x / size.width).coerceIn(0f, 1f)); change.consume() } },
                ) {
                    val w = size.width; val h = size.height
                    fun y(v: Double) = (h * (1.0 - (v - lo) / (hi - lo))).toFloat()
                    for (i in 0..4) {
                        drawLine(grid, Offset(0f, h * i / 4), Offset(w, h * i / 4), 1f)
                        drawLine(grid, Offset(w * i / 4, 0f), Offset(w * i / 4, h), 1f)
                    }
                    if (lo < 0 && hi > 0) drawLine(axis, Offset(0f, y(0.0)), Offset(w, y(0.0)), 2f)
                    visible.forEach { n ->
                        val color = Color(TRACE_COLORS[nodes.indexOf(n).coerceAtLeast(0) % TRACE_COLORS.size])
                        samples.zipWithNext().forEach { (a, b) ->
                            drawLine(color, Offset((a.time / last * w).toFloat(), y(a.volts[n] ?: 0.0)),
                                Offset((b.time / last * w).toFloat(), y(b.volts[n] ?: 0.0)), 3f, StrokeCap.Round)
                        }
                    }
                    if (cursor >= 0f) drawLine(cursorColor, Offset(w * cursor, 0f), Offset(w * cursor, h), 2f)
                }
                Text(eng(hi, "V"), Modifier.align(Alignment.TopStart), style = MaterialTheme.typography.labelSmall)
                Text(eng(lo, "V"), Modifier.align(Alignment.BottomStart), style = MaterialTheme.typography.labelSmall)
                Text(eng(stop, "s"), Modifier.align(Alignment.BottomEnd), style = MaterialTheme.typography.labelSmall)
            }
            if (cursor >= 0f) {
                val t = cursor * last
                Text("t = ${eng(t, "s")}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                visible.forEach { n ->
                    Text("$n = ${eng(Waveform.valueAt(samples, n, t), "V")}", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Text(stringResource(R.string.sim_cursor_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun Stats(node: String, s: WaveStats?) {
    if (s == null) return
    Surface(shape = MaterialTheme.shapes.large, tonalElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(stringResource(R.string.sim_stats, node), style = MaterialTheme.typography.titleSmall)
            Text("${stringResource(R.string.sim_vmin)}: ${eng(s.min, "V")}   ${stringResource(R.string.sim_vmax)}: ${eng(s.max, "V")}", style = MaterialTheme.typography.bodySmall)
            Text("${stringResource(R.string.sim_vpp)}: ${eng(s.peakToPeak, "V")}   ${stringResource(R.string.sim_mean)}: ${eng(s.mean, "V")}", style = MaterialTheme.typography.bodySmall)
            Text("RMS: ${eng(s.rms, "V")}   ${stringResource(R.string.sim_freq)}: ${s.frequency?.let { eng(it, "Hz") } ?: "—"}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
