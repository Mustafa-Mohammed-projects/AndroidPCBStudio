package com.pcbstudio.presentation.ui.project

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pcbstudio.R
import com.pcbstudio.domain.model.ProjectInfo
import com.pcbstudio.domain.repository.ProjectRepository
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
class ProjectListViewModel @Inject constructor(private val repository: ProjectRepository) : ViewModel() {
    val projects = repository.observeProjects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val error = MutableStateFlow<String?>(null)

    private fun launchSafely(block: suspend () -> Unit) = viewModelScope.launch {
        runCatching { block() }.onFailure { error.value = it.message }
    }

    fun create(name: String) = launchSafely { repository.create(name) }
    fun delete(id: Long) = launchSafely { repository.delete(id) }
    fun duplicate(p: ProjectInfo) = launchSafely { repository.duplicate(p.id, p.name + " (2)") }
    fun import(context: Context, uri: Uri) = launchSafely {
        repository.create("Imported", ProjectCodec.decode(readText(context, uri)))
    }
}

/** Home screen: recent projects. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(onOpen: (Long) -> Unit, viewModel: ProjectListViewModel = hiltViewModel()) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<ProjectInfo?>(null) }
    val context = LocalContext.current
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.import(context.applicationContext, uri)
    }
    val defaultName = stringResource(R.string.new_project)
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.app_name)) }, actions = {
                TextButton({ importer.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.import_file)) }
            })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton({ viewModel.create("$defaultName ${projects.size + 1}") }) { Text(defaultName) }
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            items(projects, key = { it.id }) { p ->
                ListItem(headlineContent = { Text(p.name) }, modifier = Modifier.clickable { onOpen(p.id) },
                    trailingContent = {
                        Row {
                            TextButton({ viewModel.duplicate(p) }) { Text(stringResource(R.string.duplicate)) }
                            TextButton({ pendingDelete = p }) { Text(stringResource(R.string.delete)) }
                        }
                    })
            }
        }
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
}
