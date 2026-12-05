package com.pcbstudio.engine.pour

import com.pcbstudio.domain.model.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Axis-aligned rectangle in mm. */
data class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
    val corners: List<Point> get() = listOf(Point(x0, y0), Point(x1, y0), Point(x1, y1), Point(x0, y1))
}

/** A thermal relief: a clear ring around a pad of the pour's net and the copper spokes that bridge it. */
data class Thermal(val center: Point, val clearRadius: Double, val spokes: List<Segment>, val spokeWidth: Double)

/** Shared geometry of copper pours: thermal reliefs and the removal of islands. */
object PourGeometry {
    private const val SPOKES = 4

    /** Thermal reliefs for plated through-hole pads of the pour's net, when [Pour.thermal] is on. */
    fun thermals(board: Board, pour: Pour): List<Thermal> {
        if (!pour.thermal || pour.isFloating) return emptyList()
        val clr = board.clearanceOf(pour)
        return board.pads.filter { it.net == pour.net && it.isThroughHole && !it.npth && it.isOn(pour.layer) }.map { p ->
            val inner = p.radius
            val outer = p.radius + clr
            val w = (p.diameter * 0.25).coerceIn(0.25, 0.6)
            val spokes = (0 until SPOKES).map { i ->
                val a = Math.PI / 4 + i * Math.PI / 2
                Segment(Point(p.center.x + inner * 0.5 * cos(a), p.center.y + inner * 0.5 * sin(a)),
                    Point(p.center.x + (outer + 0.1) * cos(a), p.center.y + (outer + 0.1) * sin(a)))
            }
            Thermal(p.center, outer, spokes, w)
        }
    }

    /**
     * Rectangles covering the parts of the pour that touch no copper of its net (islands), found on a grid.
     * Floating pours have no net, so nothing counts as an island there. The result is empty on huge boards where
     * the grid would be too coarse to trust.
     */
    fun islands(board: Board, pour: Pour): List<Box> {
        if (pour.isFloating) return emptyList()
        val poly = board.polygon
        val minX = poly.minOf { it.x }; val maxX = poly.maxOf { it.x }
        val minY = poly.minOf { it.y }; val maxY = poly.maxOf { it.y }
        val cell = max(0.25, max(maxX - minX, maxY - minY) / 1000.0)
        val nx = ((maxX - minX) / cell).toInt() + 1
        val ny = ((maxY - minY) / cell).toInt() + 1
        val clr = board.clearanceOf(pour)
        val layer = pour.layer
        val filled = BooleanArray(nx * ny)
        fun cx(i: Int) = minX + (i + 0.5) * cell
        fun cy(j: Int) = minY + (j + 0.5) * cell
        for (j in 0 until ny) for (i in 0 until nx) {
            filled[j * nx + i] = board.edgeDistance(Point(cx(i), cy(j))) >= board.rules.edgeClearance
        }
        /** Calls [f] for every cell whose centre is within [reach] of the segment. */
        fun near(seg: Segment, reach: Double, f: (Int) -> Unit) {
            val i0 = max(0, ((min(seg.a.x, seg.b.x) - reach - minX) / cell).toInt() - 1)
            val i1 = min(nx - 1, ((max(seg.a.x, seg.b.x) + reach - minX) / cell).toInt() + 1)
            val j0 = max(0, ((min(seg.a.y, seg.b.y) - reach - minY) / cell).toInt() - 1)
            val j1 = min(ny - 1, ((max(seg.a.y, seg.b.y) + reach - minY) / cell).toInt() + 1)
            for (j in j0..j1) for (i in i0..i1) if (seg.distanceTo(Point(cx(i), cy(j))) <= reach) f(j * nx + i)
        }
        for (p in board.pads.filter { pour.clears(it.net) && it.isOn(layer) }) near(Segment(p.center, p.center), p.radius + clr) { filled[it] = false }
        for (v in board.vias.filter { pour.clears(it.net) && it.isOn(layer) }) near(Segment(v.center, v.center), v.diameter / 2 + clr) { filled[it] = false }
        for (t in board.traces.filter { pour.clears(it.net) && it.layer == layer }) near(t.segment, t.width / 2 + clr) { filled[it] = false }
        for (th in thermals(board, pour)) near(Segment(th.center, th.center), th.clearRadius) { filled[it] = false }
        // Copper of the pour's own net feeds the regions next to it.
        val label = IntArray(nx * ny)
        var count = 0
        val queue = IntArray(nx * ny)
        for (start in filled.indices) {
            if (!filled[start] || label[start] != 0) continue
            count++
            var head = 0; var tail = 0
            queue[tail++] = start; label[start] = count
            while (head < tail) {
                val c = queue[head++]
                val i = c % nx; val j = c / nx
                if (i > 0 && filled[c - 1] && label[c - 1] == 0) { label[c - 1] = count; queue[tail++] = c - 1 }
                if (i < nx - 1 && filled[c + 1] && label[c + 1] == 0) { label[c + 1] = count; queue[tail++] = c + 1 }
                if (j > 0 && filled[c - nx] && label[c - nx] == 0) { label[c - nx] = count; queue[tail++] = c - nx }
                if (j < ny - 1 && filled[c + nx] && label[c + nx] == 0) { label[c + nx] = count; queue[tail++] = c + nx }
            }
        }
        val fed = BooleanArray(count + 1)
        val slack = clr + 2 * cell
        fun feed(seg: Segment, radius: Double) = near(seg, radius + slack) { if (label[it] > 0) fed[label[it]] = true }
        for (p in board.pads.filter { it.net == pour.net && it.isOn(layer) }) feed(Segment(p.center, p.center), p.radius)
        for (v in board.vias.filter { it.net == pour.net && it.isOn(layer) }) feed(Segment(v.center, v.center), v.diameter / 2)
        for (t in board.traces.filter { it.net == pour.net && it.layer == layer }) feed(t.segment, t.width / 2)
        if (count == 0) return emptyList()
        // A pour with no copper of its net at all would be one big island; leave it alone, the user sees it.
        if (fed.none { it }) return emptyList()
        val out = ArrayList<Box>()
        for (j in 0 until ny) {
            var i = 0
            while (i < nx) {
                val l = label[j * nx + i]
                if (l > 0 && !fed[l]) {
                    var k = i
                    while (k + 1 < nx && label[j * nx + k + 1] > 0 && !fed[label[j * nx + k + 1]]) k++
                    out += Box(minX + i * cell, minY + j * cell, minX + (k + 1) * cell, minY + (j + 1) * cell)
                    i = k + 1
                } else i++
            }
        }
        return out
    }
}
