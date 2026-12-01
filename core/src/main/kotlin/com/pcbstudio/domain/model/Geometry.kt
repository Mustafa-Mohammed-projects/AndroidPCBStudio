package com.pcbstudio.domain.model

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A point in board or sheet space, in millimetres. */
data class Point(val x: Double, val y: Double) {
    operator fun plus(o: Point) = Point(x + o.x, y + o.y)
    operator fun minus(o: Point) = Point(x - o.x, y - o.y)

    /** Euclidean distance to [o]. */
    fun distanceTo(o: Point): Double = hypot(x - o.x, y - o.y)

    /** Rotates around the origin by [quarterTurns] x 90 degrees counter-clockwise. */
    fun rotate(quarterTurns: Int): Point = when (Math.floorMod(quarterTurns, 4)) {
        1 -> Point(-y, x)
        2 -> Point(-x, -y)
        3 -> Point(y, -x)
        else -> this
    }
}

/** A straight segment; [a] may equal [b], in which case it behaves as a point. */
data class Segment(val a: Point, val b: Point) {
    /** Shortest distance from [p] to this segment. */
    fun distanceTo(p: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 == 0.0) return a.distanceTo(p)
        val t = max(0.0, min(1.0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / len2))
        return p.distanceTo(Point(a.x + t * dx, a.y + t * dy))
    }

    /** Shortest distance between two segments (0 when they cross). */
    fun distanceTo(o: Segment): Double {
        if (crosses(o)) return 0.0
        return minOf(distanceTo(o.a), distanceTo(o.b), o.distanceTo(a), o.distanceTo(b))
    }

    private fun crosses(o: Segment): Boolean {
        fun side(p: Point, q: Point, r: Point) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        return side(a, b, o.a) * side(a, b, o.b) < 0 && side(o.a, o.b, a) * side(o.a, o.b, b) < 0
    }
}
