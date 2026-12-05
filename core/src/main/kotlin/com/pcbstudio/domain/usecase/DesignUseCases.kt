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
            p.ref to (design.layout[p.ref] ?: LayoutEntry(insideOutline(design, Point(
                design.boardWidth * (i % columns + 0.5) / columns,
                design.boardHeight * (i / columns + 0.5) / rows,
            ))))
        }.toMap()
        return design.copy(layout = layout)
    }

    /** [wanted] if it lies inside the board outline (with a margin), else the nearest such point on a 2 mm scan. */
    private fun insideOutline(design: Design, wanted: Point): Point {
        if (design.outline.size < 3) return wanted
        val poly = design.outline
        val margin = 4.0
        if (Outlines.signedEdgeDistance(poly, wanted) >= margin) return wanted
        var best: Point? = null
        var x = 0.0
        while (x <= design.boardWidth) {
            var y = 0.0
            while (y <= design.boardHeight) {
                val p = Point(x, y)
                if (Outlines.signedEdgeDistance(poly, p) >= margin && (best == null || p.distanceTo(wanted) < best.distanceTo(wanted))) best = p
                y += 2.0
            }
            x += 2.0
        }
        return best ?: wanted
    }

    /** Physical parts with their board placement. */
    fun placements(design: Design): List<Placement> = design.schematic.parts.mapNotNull { p ->
        val component = ComponentLibrary.byId(p.componentId)?.takeIf { it.isPhysical } ?: return@mapNotNull null
        val entry = design.layout[p.ref] ?: return@mapNotNull null
        Placement(p.ref, component, entry.at, entry.rotation)
    }

    /** Mounting holes as pads without a net, so clearance, pours, routing and drill files treat them like any hole. */
    private fun holePads(design: Design): List<Pad> = design.holes.mapIndexed { i, h ->
        if (h.plated) Pad("MH${i + 1}", h.center, h.ring, null, h.drill, 0)
        else Pad("MH${i + 1}", h.center, h.drill, null, h.drill, 0, npth = true)
    }

    /** Builds the board with pads, nets and saved routing. */
    fun board(design: Design): Board {
        val nets = withPowerLabels(design).nets(pinPositions(design))
        val layers = design.boardLayers
        return Board(design.boardWidth, design.boardHeight, copperLayers = layers, singleSided = design.copperLayers == 1,
            pads = BoardBuilder.pads(placements(design), nets, layers) + holePads(design), traces = design.traces, vias = design.vias,
            netRules = design.netRules, pours = design.pours, stackup = design.stackup,
            outline = design.outline, traceColor = design.traceColor)
    }

    /**
     * Routes the board. By default old routing is discarded; with [keepExisting] the traces and vias already drawn
     * (for instance by hand) stay and only the missing connections are routed around them.
     */
    fun autoroute(design: Design, isCancelled: () -> Boolean = { false }, keepExisting: Boolean = false): RouteResult =
        Autorouter().route(board(if (keepExisting) design else design.copy(traces = emptyList(), vias = emptyList())), isCancelled)

    /**
     * Renames part [partId] and moves its board placement to the new reference. Returns null when [ref] is
     * invalid or taken (see [Schematic.refError]). Routing is kept: pads are identified by position, not name,
     * but net names inside traces refer to pins, so routing is cleared.
     */
    fun renamePart(design: Design, partId: Long, ref: String): Design? {
        val part = design.schematic.parts.firstOrNull { it.id == partId } ?: return null
        val clean = ref.trim()
        if (design.schematic.refError(partId, clean) != null) return null
        if (clean == part.ref) return design
        val parts = design.schematic.parts.map { if (it.id == partId) it.copy(ref = clean) else it }
        val layout = LinkedHashMap<String, LayoutEntry>()
        design.layout.forEach { (k, v) -> layout[if (k == part.ref) clean else k] = v }
        return design.copy(schematic = design.schematic.copy(parts = parts), layout = layout, traces = emptyList(), vias = emptyList())
    }

    /** Sets the number of copper layers (1, 2 or 4). Routing is cleared because it no longer fits. */
    fun withLayers(design: Design, layers: Int): Design =
        if (layers !in Design.LAYER_CHOICES || layers == design.copperLayers) design
        else design.copy(copperLayers = layers, traces = emptyList(), vias = emptyList(), pours = emptyList())

    /** Moves a footprint. Routing is cleared because it no longer matches the pads. */
    fun moveFootprint(design: Design, ref: String, to: Point): Design {
        val old = design.layout[ref] ?: return design
        return design.copy(layout = design.layout + (ref to old.copy(at = to)), traces = emptyList(), vias = emptyList())
    }

    /** Turns a footprint by 90 degrees. Routing is cleared because the pads moved. */
    fun rotateFootprint(design: Design, ref: String): Design {
        val old = design.layout[ref] ?: return design
        return design.copy(layout = design.layout + (ref to old.copy(rotation = (old.rotation + 1) % 4)), traces = emptyList(), vias = emptyList())
    }

    /**
     * Rotates a schematic part by 90 degrees and keeps its wires attached: every wire end that sat on a pin follows
     * the pin to its new place, with an elbow where the wire would otherwise become diagonal.
     */
    fun rotatePartWithWires(design: Design, partId: Long): Design {
        val part = design.schematic.parts.firstOrNull { it.id == partId } ?: return design
        val comp = ComponentLibrary.byId(part.componentId)
        val rotated = design.schematic.rotatePart(partId)
        if (comp == null) return design.copy(schematic = rotated)
        val newRotation = (part.rotation + 1) % 4
        val map = comp.symbol.pins.associate {
            (part.position + it.offset.rotate(part.rotation)) to (part.position + it.offset.rotate(newRotation))
        }
        return design.copy(schematic = reattach(rotated, map))
    }

    private fun lookup(map: Map<Point, Point>, p: Point): Point? =
        map.entries.firstOrNull { abs(it.key.x - p.x) < EPS && abs(it.key.y - p.y) < EPS }?.value

    /** Moves wire ends found in [map] (old to new position), inserting elbows to keep wires orthogonal. */
    private fun reattach(schematic: Schematic, map: Map<Point, Point>): Schematic {
        var nextId = schematic.freshId()
        val wires = ArrayList<Wire>()
        for (w in schematic.wires) {
            val a = w.segment.a; val b = w.segment.b
            val ta = lookup(map, a); val tb = lookup(map, b)
            val na = ta ?: a; val nb = tb ?: b
            if (ta == null && tb == null) { wires += w; continue }
            if (abs(na.x - nb.x) < EPS || abs(na.y - nb.y) < EPS) { wires += w.copy(segment = Segment(na, nb)); continue }
            val horizontal = abs(a.y - b.y) < EPS
            val onlyA = ta != null && tb == null
            val elbow = if (horizontal == onlyA) Point(na.x, nb.y) else Point(nb.x, na.y)
            wires += w.copy(segment = Segment(na, elbow))
            wires += w.copy(id = nextId++, segment = Segment(elbow, nb))
        }
        return schematic.copy(wires = wires)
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
        val map = comp.symbol.pins.associate {
            val old = part.position + it.offset.rotate(part.rotation)
            old to old + delta
        }
        return design.copy(schematic = reattach(moved, map))
    }
}
