package com.pcbstudio.data.library

import android.content.Context
import android.net.Uri
import com.pcbstudio.domain.model.Component
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.library.CustomComponents
import com.pcbstudio.engine.library.KiCadImport
import com.pcbstudio.engine.library.PadPattern
import com.pcbstudio.engine.library.PartBuilder
import com.pcbstudio.engine.library.PartSpec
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

    /** Parses [text] (a `.pcbcomp` file), stores it and registers its parts. */
    private suspend fun store(text: String): List<Component> {
        val parts = withContext(Dispatchers.Default) { CustomComponents.parse(text) }
        withContext(Dispatchers.IO) { File(dir, safeName(parts)).writeText(text) }
        ComponentLibrary.register(parts)
        mutable.value = (mutable.value.filterNot { f -> f.components.any { c -> parts.any { it.id == c.id } } } +
            UserFile(safeName(parts), parts)).sortedBy { it.fileName }
        LibraryRevision.bump()
        return parts
    }

    /** Imports a component file; returns the new parts or throws an error with a readable message. */
    suspend fun import(uri: Uri): List<Component> = store(readText(context, uri))

    /** Saves a part made in the part editor. */
    suspend fun save(spec: PartSpec): List<Component> = store(withContext(Dispatchers.Default) { PartBuilder.json(spec) })

    /**
     * Imports KiCad files: every symbol of [symbols] (a `.kicad_sym` file) and, when given, the footprint [footprint]
     * (a `.kicad_mod` file) for the first symbol. With only a footprint a part with numbered pins is made.
     */
    suspend fun importKiCad(symbols: Uri?, footprint: Uri?): List<Component> {
        val fpText = footprint?.let { readText(context, it) }
        val symText = symbols?.let { readText(context, it) }
        val texts = withContext(Dispatchers.Default) {
            val fp = fpText?.let { KiCadImport.footprint(it) }
            if (symText != null) {
                val defs = KiCadImport.symbols(symText)
                require(defs.isNotEmpty()) { "No symbols with pins found" }
                defs.mapIndexed { i, d -> PartBuilder.json(d, if (i == 0) fp else null) }.also { list ->
                    // Validate the symbol against its footprint before anything is stored.
                    if (fp != null) KiCadImport.component(defs[0], fp)
                    require(list.isNotEmpty())
                }
            } else {
                requireNotNull(fp) { "Choose a symbol or a footprint file" }
                val spec = PartSpec(fp.name, "U", "KiCad", fp.name, PartBuilder.defaultPins(PadPattern.Custom(fp.pads)), PadPattern.Custom(fp.pads),
                    fp.bodyWidth, fp.bodyDepth, fp.bodyHeight)
                listOf(PartBuilder.json(spec))
            }
        }
        return texts.flatMap { store(it) }
    }

    /** Removes a file and its parts. */
    suspend fun remove(file: UserFile) {
        withContext(Dispatchers.IO) { File(dir, file.fileName).delete() }
        ComponentLibrary.unregister(file.components.map { it.id })
        mutable.value = mutable.value.filterNot { it.fileName == file.fileName }
        LibraryRevision.bump()
    }
}
