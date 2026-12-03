package com.pcbstudio.domain.usecase

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.autorouter.Autorouter
import com.pcbstudio.engine.autorouter.RouteResult
import com.pcbstudio.engine.gerber.Placement
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.pcb.BoardBuilder
import com.pcbstudio.engine.schematic.GridSize
import com.pcbstudio.engine.schematic.NetLabel
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.engine.schematic.Wire
import com.pcbstudio.engine.schematic.snap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/** Pure functions linking the schematic to the board. */
object DesignUseCases {
    private const val EPS = 1e-6

    /** Sheet position of every pin, keyed "REF.NUMBER". */
    fun pinPositions(design: Design): Map<String, Point> = design.schematic.parts.flatMap { part ->
        ComponentLibrary.byId(part.componentId)?.symbol?.pins.orEmpty().map {
            "${part.ref}.${it.number}" to part.position + it.offset.rotate(part.rotation)
        }
    }.toMap()

    /** Snaps [raw] to a nearby pin (within [pinRadius] mm), otherwise to the grid. */
    fun snapToPinOrGrid(design: Design, raw: Point, grid: GridSize, pinRadius: Double = 2.0): Point {
        val pin = pinPositions(design).values.filter { it.distanceTo(raw) <= pinRadius }.minByOrNull { it.distanceTo(raw) }
        return pin ?: snap(raw, grid)
    }

    /** The schematic plus a net label at every power port, so ports join nets by name. */
    fun withPowerLabels(design: Design): Schematic {
        var s = design.schematic
        for (part in design.schematic.parts) {
            val c = ComponentLibrary.byId(part.componentId) ?: continue
            val net = c.powerNet ?: continue
            val at = part.position + c.symbol.pins[0].offset.rotate(part.rotation)
            s = s.copy(labels = s.labels + NetLabel(-s.labels.size - 1L - part.id, at, net))
        }
        return s
    }

    /** Gives every physical part a board position and drops layout of deleted parts. */
    fun syncLayout(design: Design): Design {
        val physical = design.schematic.parts.filter { ComponentLibrary.byId(it.componentId)?.isPhysical == true }
        val columns = ceil(sqrt(physical.size.toDouble())).toInt().coerceAtLeast(1)
        val rows = ceil(physical.size.toDouble() / columns).toInt().coerceAtLeast(1)
        val layout = physical.mapIndexed { i, p ->
            p.ref to (design.layout[p.ref] ?: LayoutEntry(Point(
                design.boardWidth * (i % columns + 0.5) / columns,
                design.boardHeight * (i / columns + 0.5) / rows,
            )))
        }.toMap()
        return design.copy(layout = layout)
    }

    /** Physical parts with their board placement. */
    fun placements(design: Design): List<Placement> = design.schematic.parts.mapNotNull { p ->
        val component = ComponentLibrary.byId(p.componentId)?.takeIf { it.isPhysical } ?: return@mapNotNull null
        val entry = design.layout[p.ref] ?: return@mapNotNull null
        Placement(p.ref, component, entry.at, entry.rotation)
    }

    /** Builds the board with pads, nets and saved routing. */
    fun board(design: Design): Board {
        val nets = withPowerLabels(design).nets(pinPositions(design))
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

    /**
     * Moves a schematic part and drags the wires attached to its pins along. A wire that would become
     * diagonal gets an elbow so the sheet stays orthogonal.
     */
    fun movePartWithWires(design: Design, partId: Long, to: Point): Design {
        val part = design.schematic.parts.firstOrNull { it.id == partId } ?: return design
        val comp = ComponentLibrary.byId(part.componentId)
        val delta = to - part.position
        val moved = design.schematic.movePart(partId, to)
        if (comp == null || (delta.x == 0.0 && delta.y == 0.0)) return design.copy(schematic = moved)
        val oldPins = comp.symbol.pins.map { part.position + it.offset.rotate(part.rotation) }
        fun isPin(p: Point) = oldPins.any { abs(it.x - p.x) < EPS && abs(it.y - p.y) < EPS }

        var nextId = moved.freshId()
        val wires = ArrayList<Wire>()
        for (w in moved.wires) {
            val a = w.segment.a; val b = w.segment.b
            val ma = isPin(a); val mb = isPin(b)
            when {
                ma && mb -> wires += w.copy(segment = Segment(a + delta, b + delta))
                !ma && !mb -> wires += w
                else -> {
                    val fixed = if (ma) b else a
                    val oldEnd = if (ma) a else b
                    val newEnd = oldEnd + delta
                    val horizontal = abs(a.y - b.y) < EPS
                    val aligned = abs(fixed.x - newEnd.x) < EPS || abs(fixed.y - newEnd.y) < EPS
                    if (aligned) {
                        wires += w.copy(segment = if (ma) Segment(newEnd, b) else Segment(a, newEnd))
                    } else {
                        val elbow = if (horizontal) Point(newEnd.x, fixed.y) else Point(fixed.x, newEnd.y)
                        val first = Segment(fixed, elbow); val second = Segment(elbow, newEnd)
                        wires += if (ma) Wire(w.id, second, w.group) else Wire(w.id, first, w.group)
                        wires += if (ma) Wire(nextId++, first, w.group) else Wire(nextId++, second, w.group)
                    }
                }
            }
        }
        return design.copy(schematic = moved.copy(wires = wires))
    }
}
