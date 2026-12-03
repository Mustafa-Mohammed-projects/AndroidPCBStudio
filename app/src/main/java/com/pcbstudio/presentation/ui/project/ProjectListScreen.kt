package com.pcbstudio.presentation.ui.project

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pcbstudio.R
import com.pcbstudio.data.settings.SettingsRepository
import com.pcbstudio.domain.model.ProjectInfo
import com.pcbstudio.domain.repository.ProjectRepository
import com.pcbstudio.presentation.icons.AppIcons
import com.pcbstudio.presentation.ui.settings.SettingsSheet
import com.pcbstudio.utils.ProjectCodec
import com.pcbstudio.utils.readText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Project management state. */
@HiltViewModel
class ProjectListViewModel @Inject constructor(
    private val repository: ProjectRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    val projects = repository.observeProjects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = settingsRepository.settings
    val error = MutableStateFlow<String?>(null)

    fun updateSettings(change: (com.pcbstudio.data.settings.AppSettings) -> com.pcbstudio.data.settings.AppSettings) =
        settingsRepository.update(change)

    private fun launchSafely(block: suspend () -> Unit) = viewModelScope.launch {
        runCatching { block() }.onFailure { error.value = it.message }
    }

    /** Creates a named project and reports its id so the caller can open it. */
    fun create(name: String, onCreated: (Long) -> Unit) = launchSafely { onCreated(repository.create(name.trim().ifEmpty { "Untitled" })) }
    fun rename(id: Long, name: String) = launchSafely { repository.rename(id, name) }
    fun delete(id: Long) = launchSafely { repository.delete(id) }
    fun duplicate(p: ProjectInfo) = launchSafely { repository.duplicate(p.id, p.name + " (2)") }
    fun import(context: Context, uri: Uri) = launchSafely {
        repository.create("Imported", ProjectCodec.decode(readText(context, uri)))
    }
}

/** Home screen: project cards, name dialog for new projects, rename / copy / delete menu, settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(onOpen: (Long) -> Unit, viewModel: ProjectListViewModel = hiltViewModel()) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<ProjectInfo?>(null) }
    var renaming by remember { mutableStateOf<ProjectInfo?>(null) }
    var creating by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.import(context.applicationContext, uri)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton({ importer.launch(arrayOf("*/*")) }) { Icon(AppIcons.Import, stringResource(R.string.import_file)) }
                    IconButton({ showSettings = true }) { Icon(AppIcons.Settings, stringResource(R.string.settings)) }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(AppIcons.Add, null) },
                text = { Text(stringResource(R.string.new_project)) },
            )
        },
    ) { padding ->
        if (projects.isEmpty()) {
            EmptyState(Modifier.padding(padding).fillMaxSize())
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(projects, key = { it.id }) { p ->
                    ProjectCard(p, onOpen = { onOpen(p.id) }, onRename = { renaming = p },
                        onDuplicate = { viewModel.duplicate(p) }, onDelete = { pendingDelete = p })
                }
            }
        }
    }

    if (creating) {
        val default = stringResource(R.string.new_project) + " " + (projects.size + 1)
        NameDialog(stringResource(R.string.new_project), default, stringResource(R.string.create),
            onDismiss = { creating = false }) { name -> creating = false; viewModel.create(name, onOpen) }
    }
    renaming?.let { p ->
        NameDialog(stringResource(R.string.rename), p.name, stringResource(R.string.save),
            onDismiss = { renaming = null }) { name -> renaming = null; viewModel.rename(p.id, name) }
    }
    pendingDelete?.let { p ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text(p.name) },
            text = { Text(stringResource(R.string.confirm_delete)) },
            confirmButton = { TextButton({ viewModel.delete(p.id); pendingDelete = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ pendingDelete = null }) { Text(stringResource(R.string.cancel)) } })
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { viewModel.error.value = null }, text = { Text(message) },
            confirmButton = { TextButton({ viewModel.error.value = null }) { Text("OK") } })
    }
    if (showSettings) SettingsSheet(settings, viewModel::updateSettings) { showSettings = false }
}

@Composable
private fun EmptyState(modifier: Modifier) {
    Column(modifier.padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.size(96.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(AppIcons.Board, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Text(stringResource(R.string.no_projects_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp))
        Text(stringResource(R.string.no_projects_body), style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun ProjectCard(p: ProjectInfo, onOpen: () -> Unit, onRename: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.size(48.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(AppIcons.Schematic, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    DateUtils.getRelativeTimeSpanString(p.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton({ menu = true }) { Icon(AppIcons.More, null) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { menu = false; onRename() },
                        leadingIcon = { Icon(AppIcons.Edit, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.duplicate)) }, { menu = false; onDuplicate() },
                        leadingIcon = { Icon(AppIcons.Copy, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.delete)) }, { menu = false; onDelete() },
                        leadingIcon = { Icon(AppIcons.Delete, null) })
                }
            }
        }
    }
}

/** Single-line name entry dialog; confirm is disabled for blank names. */
@Composable
fun NameDialog(title: String, initial: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it.take(40) }, singleLine = true,
                label = { Text(stringResource(R.string.project_name)) }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton({ onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirmLabel) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
