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
import androidx.compose.runtime.remember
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
    val nets = remember(design.schematic, design.layout) { RoutingUseCases.namedNets(design) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.board_setup)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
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
                if (nets.isEmpty()) Text(stringResource(R.string.need_named_nets), style = MaterialTheme.typography.bodySmall)
                layers.forEach { l ->
                    Text(layerName(l), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                        nets.forEach { n ->
                            FilterChip(design.pours.any { it.layer == l && it.net == n }, { onEdit { RoutingUseCases.togglePour(it, l, n) } }, { Text(n) })
                        }
                    }
                }
                if (nets.isNotEmpty()) Text(stringResource(R.string.pour_note), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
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
