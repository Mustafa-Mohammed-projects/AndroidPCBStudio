package com.pcbstudio.presentation.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.data.library.LibraryRevision
import com.pcbstudio.domain.graphics.Palette
import com.pcbstudio.domain.model.Category
import com.pcbstudio.domain.model.Component
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.presentation.components.argbColor
import com.pcbstudio.presentation.components.drawShapes
import com.pcbstudio.presentation.icons.AppIcons

/** Localised category name. */
@Composable
fun categoryLabel(c: Category): String = stringResource(
    when (c) {
        Category.RESISTOR -> R.string.cat_resistor; Category.CAPACITOR -> R.string.cat_capacitor
        Category.INDUCTOR -> R.string.cat_inductor; Category.DIODE -> R.string.cat_diode
        Category.TRANSISTOR -> R.string.cat_transistor; Category.IC -> R.string.cat_ic
        Category.MODULE -> R.string.cat_module; Category.CONNECTOR -> R.string.cat_connector
        Category.CRYSTAL -> R.string.cat_crystal; Category.RELAY -> R.string.cat_relay
        Category.TRANSFORMER -> R.string.cat_transformer; Category.SENSOR -> R.string.cat_sensor
        Category.DISPLAY -> R.string.cat_display; Category.SWITCH -> R.string.cat_switch
        Category.MISC -> R.string.cat_misc; Category.POWER -> R.string.cat_power
        Category.SOURCE -> R.string.cat_source; Category.OPTO -> R.string.cat_opto
        Category.MOTOR -> R.string.cat_motor
    },
)

/** The component's real schematic symbol, scaled to fit. */
@Composable
fun SymbolPreview(component: Component, palette: Palette, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val b = component.symbol.bounds
        if (b.width <= 0.0 || b.height <= 0.0) return@Canvas
        val s = minOf(size.width / b.width.toFloat(), size.height / b.height.toFloat()) * 0.86f
        val ox = size.width / 2f - b.center.x.toFloat() * s
        val oy = size.height / 2f - b.center.y.toFloat() * s
        withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) { drawShapes(component.symbol.shapes, palette, s) }
    }
}

/** Searchable component list with category chips and symbol previews. */
@Composable
fun LibraryPanel(palette: Palette, onPick: (Component) -> Unit, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    // Either a built-in category name or "custom:<name>" for categories created by imported parts.
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val revision = LibraryRevision.value
    val customs = remember(revision) { ComponentLibrary.customCategories() }
    val results = remember(query, category, revision) {
        val key = category
        when {
            key == null -> ComponentLibrary.search(query)
            key.startsWith("custom:") -> ComponentLibrary.search(query, customCategory = key.removePrefix("custom:"))
            else -> ComponentLibrary.search(query, Category.valueOf(key))
        }
    }
    Column(modifier) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            placeholder = { Text(stringResource(R.string.search)) }, singleLine = true,
            leadingIcon = { Icon(AppIcons.Search, null) }, shape = MaterialTheme.shapes.large,
        )
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(category == null, { category = null }, { Text(stringResource(R.string.all)) }) }
            items(Category.entries) { c ->
                FilterChip(category == c.name, { category = if (category == c.name) null else c.name }, { Text(categoryLabel(c)) })
            }
            items(customs) { name ->
                val key = "custom:$name"
                FilterChip(category == key, { category = if (category == key) null else key }, { Text(name) })
            }
        }
        Text(stringResource(R.string.components_count, results.size), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        LazyColumn {
            items(results, key = { it.id }) { c ->
                Row(Modifier.fillMaxWidth().clickable { onPick(c) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.dp, 48.dp).clip(MaterialTheme.shapes.small).background(argbColor(palette.background))) {
                        SymbolPreview(c, palette, Modifier.size(64.dp, 48.dp).padding(4.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(c.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((c.customCategory ?: categoryLabel(c.category)) + if (c.pinNamesProvided) "" else " · " + stringResource(R.string.check_pinout),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
