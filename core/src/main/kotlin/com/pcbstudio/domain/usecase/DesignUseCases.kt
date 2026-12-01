package com.pcbstudio.domain.usecase

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.autorouter.Autorouter
import com.pcbstudio.engine.autorouter.RouteResult
import com.pcbstudio.engine.gerber.Placement
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.pcb.BoardBuilder
import kotlin.math.ceil
import kotlin.math.sqrt

/** Pure functions linking the schematic to the board. */
object DesignUseCases {
    /** Sheet position of every pin, keyed "REF.NUMBER". */
    fun pinPositions(design: Design): Map<String, Point> = design.schematic.parts.flatMap { part ->
        ComponentLibrary.byId(part.componentId)?.symbol?.pins.orEmpty().map {
            "${part.ref}.${it.number}" to part.position + it.offset.rotate(part.rotation)
        }
    }.toMap()

    /** Gives every schematic part a board position and drops layout of deleted parts. */
    fun syncLayout(design: Design): Design {
        val columns = ceil(sqrt(design.schematic.parts.size.toDouble())).toInt().coerceAtLeast(1)
        val rows = ceil(design.schematic.parts.size.toDouble() / columns).toInt().coerceAtLeast(1)
        val layout = design.schematic.parts.mapIndexed { i, p ->
            p.ref to (design.layout[p.ref] ?: LayoutEntry(Point(
                design.boardWidth * (i % columns + 0.5) / columns,
                design.boardHeight * (i / columns + 0.5) / rows,
            )))
        }.toMap()
        return design.copy(layout = layout)
    }

    /** Parts with their board placement. */
    fun placements(design: Design): List<Placement> = design.schematic.parts.mapNotNull { p ->
        val component = ComponentLibrary.byId(p.componentId) ?: return@mapNotNull null
        val entry = design.layout[p.ref] ?: return@mapNotNull null
        Placement(p.ref, component, entry.at, entry.rotation)
    }

    /** Builds the board with pads, nets and saved routing. */
    fun board(design: Design): Board {
        val nets = design.schematic.nets(pinPositions(design))
        return Board(design.boardWidth, design.boardHeight, pads = BoardBuilder.pads(placements(design), nets),
            traces = design.traces, vias = design.vias)
    }

    /** Discards old routing and routes from scratch. */
    fun autoroute(design: Design, isCancelled: () -> Boolean = { false }): RouteResult =
        Autorouter().route(board(design.copy(traces = emptyList(), vias = emptyList())), isCancelled)

    /** Moves a footprint. Routing is cleared because it no longer matches the pads. */
    fun moveFootprint(design: Design, ref: String, to: Point): Design {
        val old = design.layout[ref] ?: return design
        return design.copy(layout = design.layout + (ref to old.copy(at = to)), traces = emptyList(), vias = emptyList())
    }
}
