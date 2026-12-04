package com.pcbstudio.domain.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Board outline polygons: ready-made shapes, geometry and vertex editing. All units are mm. */
object Outlines {
    const val MAX_SIZE = 500.0
    const val MIN_AREA = 25.0

    fun rectangle(w: Double, h: Double): List<Point> = listOf(Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h))

    /** Rectangle with rounded corners (radius is limited to half the shorter side). */
    fun rounded(w: Double, h: Double, radius: Double, segments: Int = 8): List<Point> {
        val r = radius.coerceIn(0.0, min(w, h) / 2)
        if (r < 0.05) return rectangle(w, h)
        val out = ArrayList<Point>()
        val centres = listOf(Point(w - r, r) to -90.0, Point(w - r, h - r) to 0.0, Point(r, h - r) to 90.0, Point(r, r) to 180.0)
        for ((c, start) in centres) for (i in 0..segments) {
            val a = Math.toRadians(start + 90.0 * i / segments)
            out += Point(c.x + r * cos(a), c.y + r * sin(a))
        }
        return out
    }

    /** Regular polygon approximating a circle of [diameter]; the default has 64 sides. */
    fun circle(diameter: Double, sides: Int = 64): List<Point> {
        val r = diameter / 2
        return (0 until sides).map { Point(r + r * cos(2 * Math.PI * it / sides), r + r * sin(2 * Math.PI * it / sides)) }
    }

    /** L shape: the rectangle w x h without the top-right corner of [cutW] x [cutH]. */
    fun lShape(w: Double, h: Double, cutW: Double, cutH: Double): List<Point> {
        val cw = cutW.coerceIn(1.0, w - 1.0); val ch = cutH.coerceIn(1.0, h - 1.0)
        return listOf(Point(0.0, 0.0), Point(w - cw, 0.0), Point(w - cw, ch), Point(w, ch), Point(w, h), Point(0.0, h))
    }

    /** Signed area; positive when the points run counter-clockwise in the y-down screen sense used by the editor. */
    fun area(pts: List<Point>): Double {
        var s = 0.0
        for (i in pts.indices) { val a = pts[i]; val b = pts[(i + 1) % pts.size]; s += a.x * b.y - b.x * a.y }
        return s / 2
    }

    private fun cross(o: Point, a: Point, b: Point) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun segmentsCross(a: Point, b: Point, c: Point, d: Point): Boolean {
        val d1 = cross(a, b, c); val d2 = cross(a, b, d); val d3 = cross(c, d, a); val d4 = cross(c, d, b)
        return d1 * d2 < 0 && d3 * d4 < 0
    }

    /** Why [pts] cannot be a board outline, or null when it is fine. */
    fun problem(pts: List<Point>): String? {
        if (pts.size < 3) return "needs at least 3 corners"
        if (pts.any { !it.x.isFinite() || !it.y.isFinite() || it.x < 0 || it.y < 0 || it.x > MAX_SIZE || it.y > MAX_SIZE }) return "out of range"
        for (i in pts.indices) for (j in i + 1 until pts.size) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]; val c = pts[j]; val d = pts[(j + 1) % pts.size]
            if (j == i + 1 || (i == 0 && j == pts.size - 1)) continue
            if (segmentsCross(a, b, c, d)) return "edges cross"
        }
        if (abs(area(pts)) < MIN_AREA) return "too small"
        return null
    }

    /** Largest x and y of the outline: the extent of the board from the origin. */
    fun extent(pts: List<Point>): Point = Point(pts.maxOf { it.x }, pts.maxOf { it.y })

    fun contains(pts: List<Point>, p: Point): Boolean {
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[j]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    /** Distance from [p] to the polygon edges, positive inside and negative outside. */
    fun signedEdgeDistance(pts: List<Point>, p: Point): Double {
        var best = Double.MAX_VALUE
        for (i in pts.indices) best = min(best, Segment(pts[i], pts[(i + 1) % pts.size]).distanceTo(p))
        return if (contains(pts, p)) best else -best
    }

    /** Index of the corner nearest to [p] within [reach], or -1. */
    fun vertexAt(pts: List<Point>, p: Point, reach: Double = 3.0): Int {
        val i = pts.indices.minByOrNull { pts[it].distanceTo(p) } ?: return -1
        return if (pts[i].distanceTo(p) <= reach) i else -1
    }

    /** Inserts a corner on the edge nearest to [p] (at the point of the edge closest to [p]). */
    fun insertVertex(pts: List<Point>, p: Point): List<Point> {
        val edge = pts.indices.minByOrNull { Segment(pts[it], pts[(it + 1) % pts.size]).distanceTo(p) } ?: return pts
        val a = pts[edge]; val b = pts[(edge + 1) % pts.size]
        val dx = b.x - a.x; val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.1, 0.9)
        return pts.take(edge + 1) + Point(a.x + dx * t, a.y + dy * t) + pts.drop(edge + 1)
    }

    fun moveVertex(pts: List<Point>, index: Int, to: Point): List<Point> =
        pts.mapIndexed { i, q -> if (i == index) to else q }

    /** Removes corner [index]; an outline keeps at least three corners. */
    fun removeVertex(pts: List<Point>, index: Int): List<Point> =
        if (pts.size <= 3 || index !in pts.indices) pts else pts.filterIndexed { i, _ -> i != index }

    /** Shortest distance between consecutive corners; used to hide corner handles on tiny edges. */
    fun shortestEdge(pts: List<Point>): Double = pts.indices.minOf { hypot(pts[it].x - pts[(it + 1) % pts.size].x, pts[it].y - pts[(it + 1) % pts.size].y) }

    /** Ear-clipping triangulation as index triples; works for any simple polygon of either winding. */
    fun triangulate(pts: List<Point>): List<Triple<Int, Int, Int>> {
        val n = pts.size
        if (n < 3) return emptyList()
        val idx = (0 until n).toMutableList()
        if (area(pts) < 0) idx.reverse()
        val out = ArrayList<Triple<Int, Int, Int>>()
        var guard = 0
        while (idx.size > 3 && guard++ < n * n) {
            var clipped = false
            for (k in idx.indices) {
                val ia = idx[(k + idx.size - 1) % idx.size]; val ib = idx[k]; val ic = idx[(k + 1) % idx.size]
                val a = pts[ia]; val b = pts[ib]; val c = pts[ic]
                if (cross(a, b, c) <= 1e-12) continue
                val blocked = idx.any { j ->
                    j != ia && j != ib && j != ic && run {
                        val p = pts[j]
                        cross(a, b, p) >= 0 && cross(b, c, p) >= 0 && cross(c, a, p) >= 0
                    }
                }
                if (blocked) continue
                out += Triple(ia, ib, ic); idx.removeAt(k); clipped = true; break
            }
            if (!clipped) break
        }
        if (idx.size == 3) out += Triple(idx[0], idx[1], idx[2])
        return out
    }

}
