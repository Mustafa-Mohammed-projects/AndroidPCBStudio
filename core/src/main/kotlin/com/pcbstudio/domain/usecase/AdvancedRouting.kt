package com.pcbstudio.domain.usecase

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.drc.clearanceRule
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Editing helpers beyond plain tracks: length measurement and tuning (serpentines), differential-pair partners and
 * a one-level push-and-shove. They work on the saved traces of a [Design] and never touch pads or vias.
 */
object AdvancedRouting {
    private fun clearanceViolations(design: Design) = DesignRuleChecker(listOf(clearanceRule)).check(DesignUseCases.board(design)).size

    /** Copper length of [net] in mm: all its track segments plus the board thickness for every via. */
    fun netLength(design: Design, net: String): Double {
        val board = DesignUseCases.board(design)
        return design.traces.filter { it.net == net }.sumOf { it.segment.a.distanceTo(it.segment.b) } +
            design.vias.count { it.net == net } * board.stackup.thickness
    }

    /** Length difference between two nets of a pair, in mm. */
    fun skew(design: Design, netA: String, netB: String): Double = abs(netLength(design, netA) - netLength(design, netB))

    // ---- length tuning -----------------------------------------------------------------------------------------------

    /**
     * Lengthens [net] to [target] mm by turning its longest straight segment into a serpentine. Fails with
     * ALREADY_LONG when the net is already that long, NO_ROOM when no straight run is long enough and NO_NET when the
     * net has no tracks. The result is only a few hundredths of a mm off the target; a clearance warning is returned
     * when the serpentine comes closer than the rules allow to something else.
     */
    fun tuneLength(design: Design, net: String, target: Double): EditResult {
        val own = design.traces.withIndex().filter { it.value.net == net }
        if (own.isEmpty()) return EditResult(design, RoutingUseCases.NO_NET)
        val extra = target - netLength(design, net)
        if (extra < 0.05) return EditResult(design, RoutingUseCases.ALREADY_LONG)
        if (!target.isFinite() || target > 5000) return EditResult(design, RoutingUseCases.BAD_SIZE)
        val (index, trace) = own.maxByOrNull { it.value.segment.a.distanceTo(it.value.segment.b) }!!
        val a = trace.segment.a; val b = trace.segment.b
        val length = a.distanceTo(b)
        val board = DesignUseCases.board(design)
        val pitch = trace.width + board.clearanceOf(trace.net) + 0.05
        val margin = 1.5
        var legs = 0; var h = 0.0
        var amp = 1.0
        while (amp <= 10.0 && legs == 0) {
            var n = ceil(extra / amp).toInt(); if (n % 2 == 1) n++
            if ((n - 1) * pitch <= length - 2 * margin) { legs = n; h = extra / n }
            amp += 0.5
        }
        if (legs == 0) return EditResult(design, RoutingUseCases.NO_ROOM)
        fun build(side: Double): Design {
            val points = meander(a, b, legs, h, pitch, margin, side)
            val pieces = points.zipWithNext().filter { (p, q) -> p.distanceTo(q) > 0.005 }.map { (p, q) -> trace.copy(segment = Segment(p, q)) }
            return design.copy(traces = design.traces.filterIndexed { i, _ -> i != index } + pieces)
        }
        val first = build(+1.0); val other = build(-1.0)
        val chosen = if (clearanceViolations(other) < clearanceViolations(first)) other else first
        val warn = clearanceViolations(chosen) > clearanceViolations(design)
        return EditResult(chosen, warning = if (warn) "clearance" else null)
    }

    /** Square-wave detour on the segment a..b: [legs] (even) legs of height [h] with [pitch] between them. */
    private fun meander(a: Point, b: Point, legs: Int, h: Double, pitch: Double, margin: Double, side: Double): List<Point> {
        val len = a.distanceTo(b)
        val u = Point((b.x - a.x) / len, (b.y - a.y) / len)
        val n = Point(-u.y * side, u.x * side)
        fun at(t: Double, off: Double) = Point(a.x + u.x * t + n.x * off, a.y + u.y * t + n.y * off)
        val span = (legs - 1) * pitch
        val start = (len - span) / 2
        val pts = ArrayList<Point>()
        pts += a
        for (i in 0 until legs) {
            val x = start + i * pitch
            // Each leg rises or falls; even legs go up, odd go down.
            if (i % 2 == 0) { pts += at(x, 0.0); pts += at(x, h) } else { pts += at(x, h); pts += at(x, 0.0) }
        }
        pts += b
        return pts
    }

    // ---- differential pairs ----------------------------------------------------------------------------------------------

    /**
     * Adds a partner track for [netA] on [layer] running parallel at [gap] mm edge to edge, on the left (side +1) or
     * right (-1) of the direction in which the chain is stored. [netA]'s tracks on the layer must form one open chain.
     * The partner's ends are free: connect them to the pads with ordinary traces.
     */
    fun addPartner(design: Design, netA: String, netB: String, layer: Int, gap: Double = 0.2, side: Int = 1): EditResult {
        if (netA == netB || netB.isBlank()) return EditResult(design, RoutingUseCases.SHORT)
        if (!gap.isFinite() || gap !in 0.05..5.0) return EditResult(design, RoutingUseCases.BAD_SIZE)
        val own = design.traces.filter { it.net == netA && it.layer == layer }
        if (own.isEmpty()) return EditResult(design, RoutingUseCases.NO_NET)
        val chain = orderChain(own) ?: return EditResult(design, RoutingUseCases.NOT_A_CHAIN)
        val width = own.first().width
        val d = (width + gap) * (if (side >= 0) 1.0 else -1.0)
        val pts = chain
        // Offset every leg, then meet neighbouring legs at the intersection of their offset lines.
        val lines = pts.zipWithNext().map { (p, q) ->
            val len = p.distanceTo(q); val nx = -(q.y - p.y) / len; val ny = (q.x - p.x) / len
            Pair(Point(p.x + nx * d, p.y + ny * d), Point(q.x + nx * d, q.y + ny * d))
        }
        val out = ArrayList<Point>()
        out += lines.first().first
        for (i in 0 until lines.size - 1) {
            val (p1, p2) = lines[i]; val (q1, q2) = lines[i + 1]
            val x = intersect(p1, p2, q1, q2) ?: p2
            // A very sharp corner would shoot the miter far away; fall back to the plain corner.
            out += if (x.distanceTo(p2) > 4 * abs(d)) p2 else x
        }
        out += lines.last().second
        val added = out.zipWithNext().filter { (p, q) -> p.distanceTo(q) > 0.005 }.map { (p, q) -> Trace(Segment(p, q), width, layer, netB) }
        val next = design.copy(traces = design.traces + added)
        return EditResult(next, warning = if (clearanceViolations(next) > clearanceViolations(design)) "clearance" else null)
    }

    private fun intersect(p1: Point, p2: Point, q1: Point, q2: Point): Point? {
        val d = (p2.x - p1.x) * (q2.y - q1.y) - (p2.y - p1.y) * (q2.x - q1.x)
        if (abs(d) < 1e-9) return null
        val t = ((q1.x - p1.x) * (q2.y - q1.y) - (q1.y - p1.y) * (q2.x - q1.x)) / d
        return Point(p1.x + t * (p2.x - p1.x), p1.y + t * (p2.y - p1.y))
    }

    /** Orders segments into one open polyline, or null when they branch, loop or are disjoint. */
    private fun orderChain(traces: List<Trace>): List<Point>? {
        val eps = 0.01
        val left = traces.map { it.segment }.toMutableList()
        if (left.isEmpty()) return null
        // Start from an end point that no other segment touches.
        fun touches(p: Point, except: Segment) = left.count { it !== except && (it.a.distanceTo(p) < eps || it.b.distanceTo(p) < eps) }
        val first = left.firstOrNull { touches(it.a, it) == 0 || touches(it.b, it) == 0 } ?: return null
        val flipped = if (touches(first.a, first) == 0) first else Segment(first.b, first.a)
        val chain = arrayListOf(flipped.a, flipped.b)
        left.remove(first)
        while (left.isNotEmpty()) {
            val end = chain.last()
            val matches = left.filter { it.a.distanceTo(end) < eps || it.b.distanceTo(end) < eps }
            if (matches.size != 1) return null
            val s = matches[0]
            chain += if (s.a.distanceTo(end) < eps) s.b else s.a
            left.remove(s)
        }
        return chain
    }

    // ---- push and shove -------------------------------------------------------------------------------------------------------

    /**
     * Like [RoutingUseCases.addTrace], but tracks of other nets that are in the way are pushed aside (one level: pushed
     * tracks are not allowed to push others). Tracks ending on a pad or via cannot move; if pushing would create a new
     * clearance problem the whole edit is refused with SHOVE_BLOCKED.
     */
    fun addTraceShove(design: Design, from: Point, to: Point, layer: Int, width: Double? = null): EditResult {
        val plain = RoutingUseCases.addTrace(design, from, to, layer, width)
        if (plain.error != null) return plain
        val added = plain.design.traces.drop(design.traces.size)
        val shoved = shoveAside(design, added)
        return if (shoved.error != null) shoved else shoved.copy(warning = plain.warning?.takeIf { shoved.design.traces.size == design.traces.size + added.size && clearanceViolations(shoved.design) > clearanceViolations(design) })
    }

    /** Adds [newTraces] to [design] and moves conflicting traces of other nets out of the way. */
    fun shoveAside(design: Design, newTraces: List<Trace>): EditResult {
        val before = clearanceViolations(design)
        var traces = design.traces.toMutableList()
        val board = DesignUseCases.board(design)
        fun fixed(p: Point) = board.pads.any { it.center.distanceTo(p) <= it.radius + 0.05 } || board.vias.any { it.center.distanceTo(p) < 0.05 }
        repeat(6) {
            var moved = false
            for (n in newTraces) {
                for (i in traces.indices) {
                    val t = traces[i]
                    if (t.layer != n.layer || t.net == n.net) continue
                    val need = (n.width + t.width) / 2 + board.clearanceBetween(n.net, t.net)
                    val dist = n.segment.distanceTo(t.segment)
                    if (dist >= need - 1e-6) continue
                    if (fixed(t.segment.a) || fixed(t.segment.b)) return EditResult(design, RoutingUseCases.SHOVE_BLOCKED)
                    val len = t.segment.a.distanceTo(t.segment.b)
                    if (len < 1e-6) continue
                    var nx = -(t.segment.b.y - t.segment.a.y) / len; var ny = (t.segment.b.x - t.segment.a.x) / len
                    val mid = Point((t.segment.a.x + t.segment.b.x) / 2, (t.segment.a.y + t.segment.b.y) / 2)
                    val near = nearestOn(n.segment, mid)
                    if ((mid.x - near.x) * nx + (mid.y - near.y) * ny < 0) { nx = -nx; ny = -ny }
                    val push = need - dist + 0.02
                    val oldA = t.segment.a; val oldB = t.segment.b
                    val newA = Point(oldA.x + nx * push, oldA.y + ny * push); val newB = Point(oldB.x + nx * push, oldB.y + ny * push)
                    traces = traces.map { o ->
                        if (o.net != t.net || o.layer != t.layer) o
                        else {
                            fun fix(p: Point) = when {
                                p.distanceTo(oldA) < 0.01 -> newA
                                p.distanceTo(oldB) < 0.01 -> newB
                                else -> p
                            }
                            o.copy(segment = Segment(fix(o.segment.a), fix(o.segment.b)))
                        }
                    }.toMutableList()
                    moved = true
                }
            }
            if (!moved) return@repeat
        }
        val result = design.copy(traces = traces + newTraces)
        if (clearanceViolations(result) > before) return EditResult(design, RoutingUseCases.SHOVE_BLOCKED)
        return EditResult(result)
    }

    private fun nearestOn(s: Segment, p: Point): Point {
        val dx = s.b.x - s.a.x; val dy = s.b.y - s.a.y
        val l2 = dx * dx + dy * dy
        if (l2 == 0.0) return s.a
        val t = (((p.x - s.a.x) * dx + (p.y - s.a.y) * dy) / l2).coerceIn(0.0, 1.0)
        return Point(s.a.x + t * dx, s.a.y + t * dy)
    }
}
