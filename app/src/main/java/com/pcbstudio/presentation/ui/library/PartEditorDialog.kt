package com.pcbstudio.presentation.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.engine.library.PadPattern
import com.pcbstudio.engine.library.PartBuilder
import com.pcbstudio.engine.library.PartPin
import com.pcbstudio.engine.library.PartSpec

private enum class Kind(val label: Int) {
    DUAL(R.string.pattern_dual), SINGLE(R.string.pattern_single), GRID(R.string.pattern_grid),
}

/**
 * Form for making a part without writing a file: name, reference prefix, footprint pattern (two rows, one row or a
 * grid), pin names and body size. The part is validated by building it before it can be saved.
 */
@Composable
fun PartEditorDialog(onDismiss: () -> Unit, onSave: (PartSpec) -> Unit) {
    var name by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("U") }
    var kind by remember { mutableStateOf(Kind.DUAL) }
    var pins by remember { mutableStateOf("8") }
    var rows by remember { mutableStateOf("4") }
    var pitch by remember { mutableStateOf("1.27") }
    var spacing by remember { mutableStateOf("5.4") }
    var pad by remember { mutableStateOf("0.6") }
    var drill by remember { mutableStateOf("0") }
    var pinNames by remember { mutableStateOf("") }
    var bodyW by remember { mutableStateOf("5") }
    var bodyD by remember { mutableStateOf("4") }
    var bodyH by remember { mutableStateOf("1.5") }
    var error by remember { mutableStateOf<String?>(null) }

    fun num(s: String) = s.replace(',', '.').toDoubleOrNull() ?: Double.NaN
    fun spec(): PartSpec {
        val pattern = when (kind) {
            Kind.DUAL -> PadPattern.Dual(pins.toIntOrNull() ?: 0, num(pitch), num(spacing), num(pad), num(drill).takeIf { it.isFinite() } ?: 0.0)
            Kind.SINGLE -> PadPattern.Single(pins.toIntOrNull() ?: 0, num(pitch), num(pad), num(drill).takeIf { it.isFinite() } ?: 0.0)
            Kind.GRID -> PadPattern.Grid(rows.toIntOrNull() ?: 0, pins.toIntOrNull() ?: 0, num(pitch), num(pad))
        }
        val numbers = PartBuilder.pads(pattern).map { it.number }
        val names = pinNames.split(',', ' ', '\n').filter { it.isNotBlank() }
        require(names.isEmpty() || names.size == numbers.size) { "Pin names: ${names.size} given, ${numbers.size} pins" }
        require(name.isNotBlank()) { "Name is empty" }
        return PartSpec(name.trim(), prefix.trim().ifEmpty { "U" }, "IC", name.trim(),
            numbers.mapIndexed { i, n -> PartPin(n, names.getOrElse(i) { "" }) }, pattern,
            num(bodyW), num(bodyD), num(bodyH))
    }

    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_part)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.part_name)) }, singleLine = true)
                OutlinedTextField(prefix, { prefix = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.part_prefix)) }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Kind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(stringResource(k.label)) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (kind == Kind.GRID) OutlinedTextField(rows, { rows = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.grid_rows)) }, singleLine = true)
                    OutlinedTextField(pins, { pins = it }, Modifier.weight(1f),
                        label = { Text(stringResource(if (kind == Kind.GRID) R.string.grid_cols else R.string.pin_count)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(pitch, { pitch = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.pitch_mm)) }, singleLine = true, keyboardOptions = decimal)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (kind == Kind.DUAL) OutlinedTextField(spacing, { spacing = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.row_spacing_mm)) }, singleLine = true, keyboardOptions = decimal)
                    OutlinedTextField(pad, { pad = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.pad_mm)) }, singleLine = true, keyboardOptions = decimal)
                    if (kind != Kind.GRID) OutlinedTextField(drill, { drill = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.drill_mm)) }, singleLine = true, keyboardOptions = decimal)
                }
                OutlinedTextField(pinNames, { pinNames = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.pin_names)) })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(bodyW, { bodyW = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.body_w)) }, singleLine = true, keyboardOptions = decimal)
                    OutlinedTextField(bodyD, { bodyD = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.body_d)) }, singleLine = true, keyboardOptions = decimal)
                    OutlinedTextField(bodyH, { bodyH = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.body_h)) }, singleLine = true, keyboardOptions = decimal)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
            }
        },
        confirmButton = {
            TextButton({
                runCatching { spec().also { PartBuilder.build(it) } }
                    .onSuccess { error = null; onSave(it) }
                    .onFailure { error = it.message ?: it.javaClass.simpleName }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
