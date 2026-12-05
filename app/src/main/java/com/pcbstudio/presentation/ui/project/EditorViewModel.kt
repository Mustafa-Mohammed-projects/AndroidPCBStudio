package com.pcbstudio.presentation.ui.project

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pcbstudio.data.settings.AppSettings
import com.pcbstudio.data.settings.SettingsRepository
import com.pcbstudio.domain.graphics.Palette
import com.pcbstudio.domain.graphics.boundsOf
import com.pcbstudio.domain.model.Board
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.render2d.PcbScene
import com.pcbstudio.engine.render2d.PcbStyle
import com.pcbstudio.engine.render2d.SchematicScene
import com.pcbstudio.engine.render2d.SvgExporter
import com.pcbstudio.domain.graphics.Bounds
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.repository.ProjectRepository
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.drc.Violation
import com.pcbstudio.engine.gerber.AssemblyExporter
import com.pcbstudio.engine.gerber.GerberExporter
import com.pcbstudio.engine.render3d.MeshFactory
import com.pcbstudio.engine.render3d.ModelExporter
import com.pcbstudio.engine.schematic.History
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.utils.ImageExport
import com.pcbstudio.utils.ProjectCodec
import com.pcbstudio.utils.writeBytes
import com.pcbstudio.utils.zip
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** UI state shared by the schematic, PCB and 3D tabs. */
data class EditorState(
    val design: Design = Design(),
    val board: Board? = null,
    val violations: List<Violation> = emptyList(),
    val name: String = "",
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val message: String? = null,
)

/** Export kinds offered by the editor. */
enum class ExportType(val fileName: String) {
    FABRICATION("fabrication.zip"), BOM("bom.csv"), PLACEMENT("pick-and-place.csv"),
    PROJECT("design.pcbproj"), GLB("board.glb"), STL("board.stl"),
    SCHEMATIC_SVG("schematic.svg"), BOARD_SVG("board.svg"),
    SCHEMATIC_PNG("schematic.png"), BOARD_PNG("board.png"),
    SCHEMATIC_PDF("schematic.pdf"), BOARD_PDF("board.pdf"),
}

/** Owns the open design, its undo history, background DRC and saving. */
@HiltViewModel
class EditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: ProjectRepository,
    private val drc: DesignRuleChecker,
    private val gerber: GerberExporter,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    val settings = settingsRepository.settings
    private val id: Long = checkNotNull(savedState["id"])
    private var history = History(Design())
    private var analysis: Job? = null
    private val saveLock = Mutex()
    private val mutable = MutableStateFlow(EditorState())
    val state = mutable.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { repository.load(id) to repository.name(id) }
                .onSuccess { (design, name) ->
                    history = History(design); publish(design)
                    mutable.update { s -> s.copy(loaded = true, name = name) }
                }
                .onFailure { e -> mutable.update { it.copy(message = e.message) } }
        }
    }

    /** Applies an edit as one undo step. Ignored until loaded or while routing. */
    fun edit(change: (Design) -> Design) {
        if (!state.value.loaded || state.value.busy) return
        commit(history.push(DesignUseCases.syncLayout(change(history.present))))
    }

    /** Applies a schematic edit; routing is cleared because connectivity may have changed. */
    fun editSchematic(change: (Schematic) -> Schematic) = edit { d ->
        val next = change(d.schematic)
        if (next == d.schematic) d else d.copy(schematic = next, traces = emptyList(), vias = emptyList())
    }

    /** Rotates a schematic part by 90 degrees; its wires follow the pins (one undo step). */
    fun rotatePart(partId: Long) = edit { d ->
        DesignUseCases.rotatePartWithWires(d, partId).let { r ->
            if (r.schematic == d.schematic) d else r.copy(traces = emptyList(), vias = emptyList())
        }
    }

    /** Names the project (shown in the title bar and printed on the board silkscreen). */
    fun rename(name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty()) return
        mutable.update { it.copy(name = clean) }
        viewModelScope.launch { runCatching { repository.rename(id, clean) } }
    }

    /** Moves a part on the schematic and drags its wires with it (one undo step). */
    fun movePart(partId: Long, to: com.pcbstudio.domain.model.Point) = edit { d ->
        DesignUseCases.movePartWithWires(d, partId, to).let { moved ->
            if (moved.schematic == d.schematic) d else moved.copy(traces = emptyList(), vias = emptyList())
        }
    }

    fun undo() { if (!state.value.busy) commit(history.undo()) }
    fun redo() { if (!state.value.busy) commit(history.redo()) }

    private fun commit(design: Design) {
        publish(design)
        viewModelScope.launch {
            withContext(NonCancellable) {
                // Always persist the newest state, even if several saves queue up.
                saveLock.withLock { runCatching { repository.save(id, history.present) } }
                    .onFailure { e -> mutable.update { it.copy(message = e.message) } }
            }
        }
    }

    private fun publish(design: Design) {
        mutable.update { it.copy(design = design, canUndo = history.canUndo, canRedo = history.canRedo) }
        analysis?.cancel()
        analysis = viewModelScope.launch {
            val (board, found) = withContext(Dispatchers.Default) {
                val b = DesignUseCases.board(design)
                b to drc.check(b)
            }
            mutable.update { it.copy(board = board, violations = found) }
        }
    }

    /** Routes the board; with [keepExisting] hand-drawn traces stay and only missing connections are added. */
    fun autoroute(keepExisting: Boolean = false) {
        if (!state.value.loaded || state.value.busy) return
        mutable.update { it.copy(busy = true) }
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) { DesignUseCases.autoroute(history.present, { !isActive }, keepExisting) }
            }
            mutable.update { it.copy(busy = false) }
            result.onSuccess { r ->
                edit { it.copy(traces = r.board.traces, vias = r.board.vias) }
                if (!r.isComplete) mutable.update { it.copy(message = "Unrouted: ${r.failed.joinToString()}") }
            }.onFailure { e -> mutable.update { it.copy(message = e.message) } }
        }
    }

    fun export(context: Context, uri: Uri, type: ExportType) {
        viewModelScope.launch {
            runCatching {
                val design = history.present
                val bytes = withContext(Dispatchers.Default) {
                    val board = DesignUseCases.board(design)
                    when (type) {
                        ExportType.FABRICATION -> com.pcbstudio.engine.export.FabPack.zip(com.pcbstudio.engine.export.FabPack.files(
                            board, DesignUseCases.placements(design), "board", state.value.name, design.prices))
                        ExportType.BOM -> com.pcbstudio.engine.export.Bom.csv(DesignUseCases.placements(design), design.prices).toByteArray()
                        ExportType.PLACEMENT -> AssemblyExporter.pickAndPlace(DesignUseCases.placements(design)).toByteArray()
                        ExportType.PROJECT -> ProjectCodec.encode(design).toByteArray()
                        ExportType.GLB -> ModelExporter.glb(MeshFactory.board(board))
                        ExportType.STL -> ModelExporter.stl(MeshFactory.board(board))
                        ExportType.SCHEMATIC_SVG -> {
                            val shapes = SchematicScene.build(design.schematic, ComponentLibrary::byId)
                            SvgExporter.export(shapes, boundsOf(shapes).expand(6.0), Palette.PAPER).toByteArray()
                        }
                        ExportType.SCHEMATIC_PNG, ExportType.SCHEMATIC_PDF -> {
                            val shapes = SchematicScene.build(design.schematic, ComponentLibrary::byId)
                            val view = boundsOf(shapes).expand(6.0)
                            if (type == ExportType.SCHEMATIC_PNG) ImageExport.png(shapes, view, Palette.PAPER, Palette.PAPER.background, 8f)
                            else ImageExport.pdf(shapes, view, Palette.PAPER, Palette.PAPER.background)
                        }
                        ExportType.BOARD_PNG, ExportType.BOARD_PDF -> {
                            val cfg: AppSettings = settings.value
                            val style = PcbStyle(color = cfg.boardColor, finish = cfg.finish)
                            val shapes = PcbScene.build(board, DesignUseCases.placements(design), style, state.value.name)
                            val view = Bounds(-3.0, -3.0, board.width + 4, board.height + 4)
                            if (type == ExportType.BOARD_PNG) ImageExport.png(shapes, view, Palette.PAPER, Palette.PAPER.background, 16f)
                            else ImageExport.pdf(shapes, view, Palette.PAPER, Palette.PAPER.background)
                        }
                        ExportType.BOARD_SVG -> {
                            val cfg: AppSettings = settings.value
                            val style = PcbStyle(color = cfg.boardColor, finish = cfg.finish)
                            val shapes = PcbScene.build(board, DesignUseCases.placements(design), style, state.value.name)
                            SvgExporter.export(shapes, Bounds(-3.0, -3.0, board.width + 4, board.height + 4), Palette.PAPER, background = null, scale = 12.0).toByteArray()
                        }
                    }
                }
                writeBytes(context, uri, bytes)
            }.onFailure { e -> mutable.update { it.copy(message = e.message) } }
        }
    }

    fun updateSettings(change: (AppSettings) -> AppSettings) = settingsRepository.update(change)

    fun dismissMessage() = mutable.update { it.copy(message = null) }
}
