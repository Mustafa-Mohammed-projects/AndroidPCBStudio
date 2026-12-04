package com.pcbstudio.data.library

import android.content.Context
import android.net.Uri
import com.pcbstudio.domain.model.Component
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.library.CustomComponents
import com.pcbstudio.utils.readText
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One imported component file and the parts it defines. */
data class UserFile(val fileName: String, val components: List<Component>)

/**
 * Imported components, stored as files in the app's private folder and registered in [ComponentLibrary] at start-up.
 * Parts persist across launches; deleting a file removes its parts from the library (placed copies keep their data
 * only while the part exists, so removal asks for confirmation in the UI).
 */
@Singleton
class UserLibraryRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val dir get() = File(context.filesDir, "user_components").apply { mkdirs() }
    private val mutable = MutableStateFlow<List<UserFile>>(emptyList())
    val files: StateFlow<List<UserFile>> = mutable.asStateFlow()

    init { reload() }

    private fun reload() {
        val loaded = ArrayList<UserFile>()
        for (f in dir.listFiles { x -> x.isFile && x.extension == "pcbcomp" }.orEmpty().sortedBy { it.name }) {
            runCatching {
                val parts = CustomComponents.import(f.readText())
                loaded += UserFile(f.name, parts)
            }.onFailure { /* a damaged file is skipped, never crashes start-up */ }
        }
        mutable.value = loaded
        LibraryRevision.bump()
    }

    private fun safeName(parts: List<Component>) =
        parts.first().id.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60) + ".pcbcomp"

    /** Imports a component file; returns the new parts or throws an error with a readable message. */
    suspend fun import(uri: Uri): List<Component> {
        val text = readText(context, uri)
        val parts = withContext(Dispatchers.Default) { CustomComponents.parse(text) }
        withContext(Dispatchers.IO) {
            // Parsing succeeded: store the original text, then register.
            File(dir, safeName(parts)).writeText(text)
        }
        ComponentLibrary.register(parts)
        mutable.value = (mutable.value.filterNot { f -> f.components.any { c -> parts.any { it.id == c.id } } } +
            UserFile(safeName(parts), parts)).sortedBy { it.fileName }
        LibraryRevision.bump()
        return parts
    }

    /** Removes a file and its parts. */
    suspend fun remove(file: UserFile) {
        withContext(Dispatchers.IO) { File(dir, file.fileName).delete() }
        ComponentLibrary.unregister(file.components.map { it.id })
        mutable.value = mutable.value.filterNot { it.fileName == file.fileName }
        LibraryRevision.bump()
    }
}
