package com.pcbstudio.presentation.ui.project

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.export.Bom
import com.pcbstudio.engine.export.Supplier

/** Bill of materials: quantities, editable unit prices, the total and search links for each supplier. */
@Composable
fun BomDialog(design: Design, onPrices: (Map<String, Double>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lines = Bom.lines(DesignUseCases.placements(design), design.prices)
    val (sum, missing) = Bom.total(lines)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bom)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (lines.isEmpty()) Text(stringResource(R.string.bom_empty))
                lines.forEach { l ->
                    var price by remember(l.componentId) { mutableStateOf(l.unitPrice?.toString().orEmpty()) }
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text("${l.quantity} × ${l.name}", style = MaterialTheme.typography.titleSmall)
                        Text(l.refs.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(price, {
                                price = it
                                val v = it.replace(',', '.').toDoubleOrNull()
                                onPrices(if (v != null && v >= 0) design.prices + (l.componentId to v) else design.prices - l.componentId)
                            }, Modifier.width(120.dp), label = { Text(stringResource(R.string.unit_price)) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            l.total?.let { Text(String.format(java.util.Locale.US, "= %.2f", it)) }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            Supplier.entries.forEach { sup ->
                                TextButton({
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.link(sup))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                }) { Text(sup.label) }
                            }
                        }
                    }
                    HorizontalDivider()
                }
                Text(stringResource(R.string.bom_total, String.format(java.util.Locale.US, "%.2f", sum)) +
                    if (missing > 0) "  ·  " + stringResource(R.string.bom_missing, missing) else "",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.done)) } },
    )
}
