package com.pcbstudio.presentation.ui.pcb

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Trace
import com.pcbstudio.presentation.icons.AppIcons

/** Colours (0xRRGGBB) offered for traces; null in the UI means "automatic". */
val TraceColors = listOf(0xFFC400, 0xFFFFFF, 0xE67E22, 0x2196F3, 0x4CAF50, 0xF44336, 0x9C27B0, 0x111111)
val TraceWidths = listOf(0.15, 0.2, 0.25, 0.3, 0.4, 0.5, 0.8, 1.0, 1.5)

/** A round colour swatch; [color] null draws the "automatic" swatch. */
@Composable
fun ColorSwatch(color: Int?, selected: Boolean, onClick: () -> Unit) {
    val fill = if (color == null) MaterialTheme.colorScheme.surfaceVariant else Color(0xFF000000.toInt() or color)
    val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Surface(
        Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onClick),
        shape = CircleShape, color = fill, border = BorderStroke(if (selected) 3.dp else 1.dp, ring),
    ) {
        if (color == null) Text("A", Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Width / colour editor shown for the selected trace. */
@Composable
fun TraceStyleBar(
    trace: Trace,
    wholeNet: Boolean,
    onWholeNet: (Boolean) -> Unit,
    onWidth: (Double) -> Unit,
    onColor: (Int?) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    lengthMm: Double = 0.0,
    onTune: () -> Unit = {},
    onPartner: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxWidth().padding(8.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 6.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.trace_style) + if (trace.net.isNotEmpty()) " · ${trace.net}" else "",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                )
                FilterChip(wholeNet, { onWholeNet(!wholeNet) }, { Text(stringResource(R.string.whole_net)) })
                IconButton(onDelete) { Icon(AppIcons.Delete, stringResource(R.string.delete)) }
                IconButton(onClose) { Text("✕") }
            }
            Text(stringResource(R.string.trace_width), style = MaterialTheme.typography.labelMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TraceWidths.forEach { w ->
                    FilterChip(kotlin.math.abs(trace.width - w) < 1e-6, { onWidth(w) }, { Text("$w") })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.net_length, String.format(java.util.Locale.US, "%.2f", lengthMm)), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                androidx.compose.material3.OutlinedButton(onTune) { Text(stringResource(R.string.tune_length)) }
                androidx.compose.material3.OutlinedButton(onPartner) { Text(stringResource(R.string.diff_partner)) }
            }
            Text(stringResource(R.string.trace_color), style = MaterialTheme.typography.labelMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ColorSwatch(null, trace.color == null) { onColor(null) }
                TraceColors.forEach { c -> ColorSwatch(c, trace.color == c) { onColor(c) } }
            }
        }
    }
}
