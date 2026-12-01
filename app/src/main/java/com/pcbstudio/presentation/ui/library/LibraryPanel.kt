package com.pcbstudio.presentation.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Category
import com.pcbstudio.domain.model.Component
import com.pcbstudio.engine.library.ComponentLibrary

/** Searchable, filterable component list. */
@Composable
fun LibraryPanel(onPick: (Component) -> Unit, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<Category?>(null) }
    val results = remember(query, category) { ComponentLibrary.search(query, category) }
    Column(modifier) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(8.dp),
            label = { Text(stringResource(R.string.search)) }, singleLine = true)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(Category.entries) { c ->
                FilterChip(category == c, { category = if (category == c) null else c }, { Text(c.name) })
            }
        }
        LazyColumn {
            items(results, key = { it.id }) { c ->
                ListItem(headlineContent = { Text(c.name) },
                    supportingContent = { if (!c.pinNamesProvided) Text(stringResource(R.string.check_pinout)) },
                    modifier = Modifier.clickable { onPick(c) })
            }
        }
    }
}
