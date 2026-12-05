package com.pcbstudio.presentation.ui.pcb

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.pcbstudio.domain.model.Pour
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.Stackup
import com.pcbstudio.domain.usecase.RoutingUseCases
import kotlin.math.abs

private val WIDTHS = listOf(0.25, 0.4, 0.5, 0.8, 1.0)
private val CLEARANCES = listOf(0.2, 0.3, 0.4, 0.6)

@Composable
private fun SectionTitle(text: String) =
    Text(text, Modifier.padding(top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

/**
 * Board setup: stack-up (thickness, copper weight), copper pours per layer and net rules (trace width and clearance
 * per named net). Rules apply to routing done afterwards, so re-run the autorouter after changing them.
 */
@Composable
fun BoardSetupDialog(
    design: Design,
    onEdit: ((Design) -> Design) -> Unit,
    layers: List<Int>,
    layerName: (Int) -> String,
    onDismiss: () -> Unit,
) {
    var shape by remember { mutableStateOf(RoutingUseCases.BoardShape.RECTANGLE) }
    var wText by remember { mutableStateOf(design.boardWidth.toString().removeSuffix(".0")) }
    var hText by remember { mutableStateOf(design.boardHeight.toString().removeSuffix(".0")) }
    var rText by remember { mutableStateOf("4") }
    var sizeError by remember { mutableStateOf(false) }
    val nets = remember(design.schematic, design.layout) { RoutingUseCases.namedNets(design) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.board_setup)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                SectionTitle(stringResource(R.string.board_shape))
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    listOf(
                        RoutingUseCases.BoardShape.RECTANGLE to R.string.shape_rect, RoutingUseCases.BoardShape.ROUNDED to R.string.shape_rounded,
                        RoutingUseCases.BoardShape.CIRCLE to R.string.shape_circle, RoutingUseCases.BoardShape.L_SHAPE to R.string.shape_l,
                    ).forEach { (sh, label) -> FilterChip(shape == sh, { shape = sh }, { Text(stringResource(label)) }) }
                }
                val number = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(wText, { wText = it; sizeError = false },
                        Modifier.weight(1f), label = { Text(stringResource(if (shape == RoutingUseCases.BoardShape.CIRCLE) R.string.diameter_mm else R.string.width_mm)) },
                        singleLine = true, keyboardOptions = number, isError = sizeError)
                    if (shape != RoutingUseCases.BoardShape.CIRCLE) OutlinedTextField(hText, { hText = it; sizeError = false },
                        Modifier.weight(1f), label = { Text(stringResource(R.string.height_mm)) }, singleLine = true, keyboardOptions = number, isError = sizeError)
                    if (shape == RoutingUseCases.BoardShape.ROUNDED) OutlinedTextField(rText, { rText = it },
                        Modifier.weight(1f), label = { Text(stringResource(R.string.corner_radius)) }, singleLine = true, keyboardOptions = number)
                }
                if (sizeError) Text(stringResource(R.string.err_bad_size), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                OutlinedButton({
                    val w = wText.replace(',', '.').toDoubleOrNull() ?: Double.NaN
                    val h = if (shape == RoutingUseCases.BoardShape.CIRCLE) w else hText.replace(',', '.').toDoubleOrNull() ?: Double.NaN
                    val r = rText.replace(',', '.').toDoubleOrNull() ?: 4.0
                    val res = RoutingUseCases.applyShape(design, shape, w, h, r)
                    sizeError = !res.ok
                    if (res.ok) onEdit { RoutingUseCases.applyShape(it, shape, w, h, r).design }
                }, Modifier.fillMaxWidth().padding(top = 6.dp)) { Text(stringResource(R.string.apply)) }
                Text(stringResource(R.string.shape_hint), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)

                SectionTitle(stringResource(R.string.default_trace_color))
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    ColorSwatch(null, design.traceColor == null) { onEdit { RoutingUseCases.setTraceColor(it, null) } }
                    TraceColors.forEach { c -> ColorSwatch(c, design.traceColor == c) { onEdit { RoutingUseCases.setTraceColor(it, c) } } }
                }

                SectionTitle(stringResource(R.string.stackup))
                Text(stringResource(R.string.thickness_mm), style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    Stackup.THICKNESSES.forEach { t ->
                        FilterChip(abs(design.stackup.thickness - t) < 1e-6, { onEdit { RoutingUseCases.setStackup(it, t, it.stackup.copperOz) } }, { Text("$t") })
                    }
                }
                Text(stringResource(R.string.copper_oz), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    Stackup.COPPER_WEIGHTS.forEach { oz ->
                        FilterChip(abs(design.stackup.copperOz - oz) < 1e-6, { onEdit { RoutingUseCases.setStackup(it, it.stackup.thickness, oz) } }, { Text("$oz oz") })
                    }
                }

                SectionTitle(stringResource(R.string.pours))
                layers.forEach { l ->
                    val current = design.pours.firstOrNull { it.layer == l }?.net
                    Text(layerName(l), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                        FilterChip(current == null, { onEdit { RoutingUseCases.setPour(it, l, null) } }, { Text(stringResource(R.string.pour_none)) })
                        FilterChip(current == Pour.FLOATING, { onEdit { RoutingUseCases.setPour(it, l, Pour.FLOATING) } }, { Text(stringResource(R.string.pour_floating)) })
                        nets.forEach { n ->
                            FilterChip(current == n, { onEdit { RoutingUseCases.setPour(it, l, n) } }, { Text(n) })
                        }
                        val pour = design.pours.firstOrNull { it.layer == l }
                        if (pour != null && !pour.isFloating) FilterChip(pour.thermal, { onEdit { RoutingUseCases.setThermal(it, l, !pour.thermal) } }, { Text(stringResource(R.string.thermal_relief)) })
                    }
                }
                Text(stringResource(R.string.pour_note), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)

                SectionTitle(stringResource(R.string.net_rules))
                OutlinedButton({ onEdit { RoutingUseCases.applyPowerPreset(it) } }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.power_preset)) }
                nets.forEach { n ->
                    val rule = design.netRules[n]
                    Text(n, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                        FilterChip(rule?.width == null, { onEdit { RoutingUseCases.setNetRule(it, n, null, it.netRules[n]?.clearance) } }, { Text(stringResource(R.string.default_label)) })
                        WIDTHS.forEach { w ->
                            FilterChip(rule?.width?.let { abs(it - w) < 1e-6 } == true,
                                { onEdit { RoutingUseCases.setNetRule(it, n, w, it.netRules[n]?.clearance) } }, { Text("$w") })
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                        FilterChip(rule?.clearance == null, { onEdit { RoutingUseCases.setNetRule(it, n, it.netRules[n]?.width, null) } }, { Text(stringResource(R.string.default_label)) })
                        CLEARANCES.forEach { c ->
                            FilterChip(rule?.clearance?.let { abs(it - c) < 1e-6 } == true,
                                { onEdit { RoutingUseCases.setNetRule(it, n, it.netRules[n]?.width, c) } }, { Text("⌀ $c") })
                        }
                    }
                }
                Text(stringResource(R.string.reroute_note), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("OK") } },
    )
}
