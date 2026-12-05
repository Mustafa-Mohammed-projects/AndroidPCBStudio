package com.pcbstudio.domain.usecase

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.drc.clearanceRule
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToLong

/** Outcome of a manual routing edit: the new [design], or the unchanged one plus an [error] code. */
data class EditResult(val design: Design, val error: String? = null, val warning: String? = null) {
    val ok: Boolean get() = error == null
}

/** Hand routing, net classes, copper pours and stack-up. Pure functions over [Design]. */
object RoutingUseCases {
    /** Codes returned in [EditResult.error]. The UI maps them to texts. */
    const val NO_NET = "no-net"
    const val SHORT = "short"
    const val WRONG_LAYER = "wrong-layer"
    const val SINGLE_SIDED = "single-sided"
    const val TOO_SHORT = "too-short"

    private const val PICK = 1.2
    private const val EPS = 1e-6

    /** What lies under a point on [layer]: its net and exact anchor position. */
    data class Anchor(val at: Point, val net: String?, val wrongLayer: Boolean = false)

    private fun snapGrid(p: Point, grid: Double) =
        Point((p.x / grid).roundToLong() * grid, (p.y / grid).roundToLong() * grid)

    /** Finds a pad, via or trace end near [p]; falls back to a grid point (net null). */
    fun anchorAt(board: Board, p: Point, layer: Int, grid: Double = 0.25): Anchor {
        board.pads.filter { it.center.distanceTo(p) <= maxOf(it.radius, PICK) }.minByOrNull { it.center.distanceTo(p) }?.let {
            return Anchor(it.center, it.net, wrongLayer = !it.isOn(layer))
        }
        board.vias.filter { it.center.distanceTo(p) <= maxOf(it.diameter / 2, PICK) }.minByOrNull { it.center.distanceTo(p) }?.let {
            return Anchor(it.center, it.net)
        }
        board.traces.filter { it.layer == layer }.flatMap { t -> listOf(t.segment.a, t.segment.b).map { it to t.net } }
            .filter { it.first.distanceTo(p) <= PICK }.minByOrNull { it.first.distanceTo(p) }?.let { return Anchor(it.first, it.second) }
        // Along a trace: join in the middle of it.
        board.traces.filter { it.layer == layer && it.segment.distanceTo(p) <= maxOf(it.width, 0.5) }
            .minByOrNull { it.segment.distanceTo(p) }?.let { t ->
                val g = snapGrid(p, grid)
                return Anchor(g, t.net)
            }
        return Anchor(snapGrid(p, grid), null)
    }

    /** Points of a route from [a] to [b]: straight when axis aligned or at 45 degrees, otherwise a 45 degree elbow. */
    fun route(a: Point, b: Point): List<Point> {
        val dx = b.x - a.x; val dy = b.y - a.y
        if (abs(dx) < EPS || abs(dy) < EPS || abs(abs(dx) - abs(dy)) < EPS) return listOf(a, b)
        val d = min(abs(dx), abs(dy))
        val elbow = if (abs(dx) > abs(dy)) Point(b.x - Math.signum(dx) * (abs(dx) - d), a.y + Math.signum(dy) * d)
        else Point(a.x + Math.signum(dx) * d, b.y - Math.signum(dy) * (abs(dy) - d))
        return listOf(a, elbow, b)
    }

    /**
     * Draws a trace from [from] to [to] on [layer]. The net is taken from the pad, via or trace under the start point
     * (or, failing that, the end point). Ending on copper of another net is refused.
     * [EditResult.warning] is "clearance" when the new copper is too close to other copper.
     */
    fun addTrace(design: Design, from: Point, to: Point, layer: Int, width: Double? = null): EditResult {
        val board = DesignUseCases.board(design)
        val usable = if (design.copperLayers == 1) listOf(board.copperLayers - 1) else (0 until board.copperLayers).toList()
        if (layer !in usable) return EditResult(design, SINGLE_SIDED)
        val a = anchorAt(board, from, layer)
        val b = anchorAt(board, to, layer)
        if (a.wrongLayer || b.wrongLayer) return EditResult(design, WRONG_LAYER)
        val net = a.net ?: b.net ?: return EditResult(design, NO_NET)
        if (a.net != null && b.net != null && a.net != b.net) return EditResult(design, SHORT)
        val pts = route(a.at, b.at)
        if (pts.zipWithNext().all { (p, q) -> p.distanceTo(q) < 0.01 }) return EditResult(design, TOO_SHORT)
        val w = width ?: board.widthOf(net)
        val added = pts.zipWithNext().filter { (p, q) -> p.distanceTo(q) >= 0.01 }.map { (p, q) -> Trace(Segment(p, q), w, layer, net) }
        val next = design.copy(traces = design.traces + added)
        val before = DesignRuleChecker(listOf(clearanceRule)).check(board).size
        val after = DesignRuleChecker(listOf(clearanceRule)).check(DesignUseCases.board(next)).size
        return EditResult(next, warning = if (after > before) "clearance" else null)
    }

    /** Puts a through via at [at] on copper of a net (pad, trace end or via). Needs a net and a multi-layer board. */
    fun addVia(design: Design, at: Point, layer: Int = 0): EditResult {
        if (design.copperLayers == 1) return EditResult(design, SINGLE_SIDED)
        val board = DesignUseCases.board(design)
        val a = anchorAt(board, at, layer)
        val net = a.net ?: return EditResult(design, NO_NET)
        val r = board.rules
        if (board.vias.any { it.center.distanceTo(a.at) < 0.01 }) return EditResult(design)
        val via = Via(a.at, r.viaDiameter, r.viaDrill, net, 0, board.copperLayers - 1)
        return EditResult(design.copy(vias = design.vias + via))
    }

    /** Removes the trace segment (on [layer], or any layer when null) or via nearest to [p], if within reach. */
    fun deleteAt(design: Design, p: Point, layer: Int? = null): Design {
        val trace = design.traces.filter { layer == null || it.layer == layer }
            .filter { it.segment.distanceTo(p) <= maxOf(it.width / 2, 0.6) }.minByOrNull { it.segment.distanceTo(p) }
        val via = design.vias.filter { it.center.distanceTo(p) <= maxOf(it.diameter / 2, 0.6) }.minByOrNull { it.center.distanceTo(p) }
        return when {
            via != null && (trace == null || via.center.distanceTo(p) <= trace.segment.distanceTo(p)) -> design.copy(vias = design.vias - via)
            trace != null -> design.copy(traces = design.traces - trace)
            else -> design
        }
    }

    /** Removes all routing of [net]. */
    fun ripUp(design: Design, net: String): Design =
        design.copy(traces = design.traces.filter { it.net != net }, vias = design.vias.filter { it.net != net })

    // ---- Net classes -------------------------------------------------------------------------------------------

    private val AUTO_NAME = Regex("N\\d+")
    private val POWER_NAME = Regex("(?i)(GND|AGND|DGND|VCC|VDD|VSS|VBAT|VIN|[+-]\\d+V\\d*|[+-]?\\d+V\\d*)")

    /** Nets that carry a user-given name (net label or power port). Rules attach to names, so auto names (N1) are left out. */
    fun namedNets(design: Design): List<String> =
        DesignUseCases.board(design).pads.mapNotNull { it.net }.distinct().filter { !AUTO_NAME.matches(it) }.sorted()

    /** Sets the rule of [net]; both null removes it. Existing routing of that net is kept (re-route to apply). */
    fun setNetRule(design: Design, net: String, width: Double?, clearance: Double?): Design {
        val rule = NetRule(width?.takeIf { it in 0.05..10.0 }, clearance?.takeIf { it in 0.05..5.0 })
        return design.copy(netRules = if (rule.isDefault) design.netRules - net else design.netRules + (net to rule))
    }

    /** Gives every power-looking net (GND, VCC, +5V...) the trace width [width]. */
    fun applyPowerPreset(design: Design, width: Double = 0.5): Design =
        namedNets(design).filter { POWER_NAME.matches(it) }.fold(design) { d, n ->
            setNetRule(d, n, width, d.netRules[n]?.clearance)
        }

    // ---- Pours and stack-up ------------------------------------------------------------------------------------

    /** Adds a pour of [net] on [layer], or removes it when one exists. Single-sided boards only pour the bottom layer. */
    fun togglePour(design: Design, layer: Int, net: String): Design {
        val existing = design.pours.firstOrNull { it.layer == layer && it.net == net }
        if (existing != null) return design.copy(pours = design.pours - existing)
        if (layer !in 0 until design.boardLayers) return design
        if (design.copperLayers == 1 && layer != design.boardLayers - 1) return design
        if (design.pours.any { it.layer == layer }) return design.copy(pours = design.pours.filter { it.layer != layer } + Pour(layer, net))
        return design.copy(pours = design.pours + Pour(layer, net))
    }

    /**
     * Sets the pour of [layer]: a net name pours that net, [Pour.FLOATING] pours copper connected to nothing,
     * and null removes the pour. A layer holds at most one pour.
     */
    fun setPour(design: Design, layer: Int, net: String?): Design {
        val others = design.pours.filter { it.layer != layer }
        if (net == null) return design.copy(pours = others)
        if (layer !in 0 until design.boardLayers) return design
        if (design.copperLayers == 1 && layer != design.boardLayers - 1) return design
        return design.copy(pours = others + Pour(layer, net, thermal = design.pours.firstOrNull { it.layer == layer }?.thermal ?: false))
    }

    // ---- Trace style -------------------------------------------------------------------------------------------

    /** Index of the trace nearest to [p] within reach, preferring the top layer, or -1. */
    fun traceAt(design: Design, p: Point, reach: Double = 0.8): Int =
        design.traces.indices.filter { design.traces[it].segment.distanceTo(p) <= maxOf(design.traces[it].width / 2, reach) }
            .minWithOrNull(compareBy({ design.traces[it].segment.distanceTo(p) }, { design.traces[it].layer }))
            ?: -1

    /**
     * Changes the width and/or colour of trace [index]; with [wholeNet] every trace of the same net changes.
     * [color] null keeps the colour, [clearColor] removes a custom colour. [EditResult.warning] is "clearance" when
     * a wider trace now sits too close to other copper.
     */
    fun styleTrace(design: Design, index: Int, width: Double? = null, color: Int? = null, clearColor: Boolean = false, wholeNet: Boolean = false): EditResult {
        val t = design.traces.getOrNull(index) ?: return EditResult(design)
        val w = width?.takeIf { it in 0.1..5.0 }
        val next = design.copy(traces = design.traces.mapIndexed { i, x ->
            if (i == index || (wholeNet && x.net == t.net)) x.copy(
                width = w ?: x.width,
                color = if (clearColor) null else (color?.and(0xFFFFFF) ?: x.color),
            ) else x
        })
        if (w == null) return EditResult(next)
        val before = DesignRuleChecker(listOf(clearanceRule)).check(DesignUseCases.board(design)).size
        val after = DesignRuleChecker(listOf(clearanceRule)).check(DesignUseCases.board(next)).size
        return EditResult(next, warning = if (after > before) "clearance" else null)
    }

    /** Default colour (0xRRGGBB) of traces that have none of their own; null = automatic. */
    fun setTraceColor(design: Design, color: Int?): Design = design.copy(traceColor = color?.and(0xFFFFFF))

    // ---- Board shape -------------------------------------------------------------------------------------------

    enum class BoardShape { RECTANGLE, ROUNDED, CIRCLE, L_SHAPE }

    const val BAD_SIZE = "bad-size"
    const val BAD_HOLE = "bad_hole"
    const val NO_ROOM = "no_room"
    const val ALREADY_LONG = "already_long"
    const val NOT_A_CHAIN = "not_a_chain"
    const val SHOVE_BLOCKED = "shove_blocked"
    const val BAD_OUTLINE = "bad-outline"

    /** The outline to edit: the stored polygon, or the board rectangle. */
    fun editableOutline(design: Design): List<Point> =
        if (design.outline.size >= 3) design.outline else Outlines.rectangle(design.boardWidth, design.boardHeight)

    /** Gives the board a ready-made shape of [w] x [h] mm ([radius] for rounded corners). Parts and routing stay put. */
    fun applyShape(design: Design, shape: BoardShape, w: Double, h: Double, radius: Double = 4.0): EditResult {
        if (!w.isFinite() || !h.isFinite() || w !in 10.0..Outlines.MAX_SIZE || h !in 10.0..Outlines.MAX_SIZE) return EditResult(design, BAD_SIZE)
        val d = if (shape == BoardShape.CIRCLE) w else 0.0
        val outline = when (shape) {
            BoardShape.RECTANGLE -> emptyList()
            BoardShape.ROUNDED -> Outlines.rounded(w, h, radius)
            BoardShape.CIRCLE -> Outlines.circle(d)
            BoardShape.L_SHAPE -> Outlines.lShape(w, h, w / 2, h / 2)
        }
        val height = if (shape == BoardShape.CIRCLE) d else h
        return EditResult(design.copy(outline = outline, boardWidth = w, boardHeight = height))
    }

    /** Replaces the outline by [pts] (free polygon). The board size follows the outline extent. */
    fun setOutline(design: Design, pts: List<Point>): EditResult {
        if (Outlines.problem(pts) != null) return EditResult(design, BAD_OUTLINE)
        val e = Outlines.extent(pts)
        return EditResult(design.copy(outline = pts, boardWidth = maxOf(1.0, e.x), boardHeight = maxOf(1.0, e.y)))
    }

    /** Sets the finished thickness (mm) and copper weight (oz). */
    fun setStackup(design: Design, thickness: Double, copperOz: Double): Design =
        design.copy(stackup = Stackup(thickness.coerceIn(0.4, 4.0), copperOz.coerceIn(0.25, 4.0)))

    // ---- Mounting holes and pour options -----------------------------------------------------------------------

    /** Adds a mounting hole of [drill] mm at [at]; a [ring] larger than the drill makes it plated. */
    fun addHole(design: Design, at: Point, drill: Double = 3.2, ring: Double = 0.0): EditResult {
        if (!drill.isFinite() || drill !in 0.2..20.0 || !ring.isFinite() || ring !in 0.0..40.0) return EditResult(design, BAD_SIZE)
        val outline = editableOutline(design)
        if (Outlines.signedEdgeDistance(outline, at) < drill / 2 + 0.3) return EditResult(design, BAD_HOLE)
        if (design.holes.any { it.center.distanceTo(at) < (it.drill + drill) / 2 + 0.25 }) return EditResult(design, BAD_HOLE)
        return EditResult(design.copy(holes = design.holes + Hole(at, drill, ring)))
    }

    /** Index of the mounting hole under [p] (within its radius or 1.5 mm), or -1. */
    fun holeAt(design: Design, p: Point): Int =
        design.holes.indices.filter { design.holes[it].center.distanceTo(p) <= maxOf(design.holes[it].drill / 2, 1.5) }
            .minByOrNull { design.holes[it].center.distanceTo(p) } ?: -1

    fun removeHole(design: Design, index: Int): Design =
        if (index in design.holes.indices) design.copy(holes = design.holes.filterIndexed { i, _ -> i != index }) else design

    fun moveHole(design: Design, index: Int, to: Point): EditResult {
        val h = design.holes.getOrNull(index) ?: return EditResult(design)
        val others = design.copy(holes = design.holes.filterIndexed { i, _ -> i != index })
        val r = addHole(others, to, h.drill, h.ring)
        return if (r.ok) EditResult(r.design.copy(holes = r.design.holes.let { l -> l.take(index) + l.last() + l.drop(index).dropLast(1) }))
        else r
    }

    /** One hole of [drill] mm in each corner of the board's bounding box, [inset] mm from the edges (rectangular boards). */
    fun cornerHoles(design: Design, drill: Double = 3.2, ring: Double = 0.0, inset: Double = 4.0): EditResult {
        var d = design
        val pts = listOf(Point(inset, inset), Point(design.boardWidth - inset, inset),
            Point(design.boardWidth - inset, design.boardHeight - inset), Point(inset, design.boardHeight - inset))
        for (pt in pts) {
            val r = addHole(d, pt, drill, ring)
            if (!r.ok) return r.copy(design = design)
            d = r.design
        }
        return EditResult(d)
    }

    /** Turns thermal relief (spoked connection of through-hole pads) on or off for the pour of [layer]. */
    fun setThermal(design: Design, layer: Int, on: Boolean): Design =
        design.copy(pours = design.pours.map { if (it.layer == layer) it.copy(thermal = on) else it })
}
