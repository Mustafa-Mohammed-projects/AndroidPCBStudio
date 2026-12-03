package com.pcbstudio.domain.graphics

import com.pcbstudio.domain.model.Point
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Theme roles used by schematic art. Real colours have alpha != 1, so roles never collide with them. */
object Role {
    const val BODY = 0x01000001
    const val FILL = 0x01000002
    const val TEXT = 0x01000003
    const val PIN_TEXT = 0x01000004
    const val ACCENT = 0x01000005
    const val WIRE = 0x01000006
    const val WARN = 0x01000007

    /** True when [c] is a role, not a literal colour. */
    fun isRole(c: Int) = (c ushr 24) == 1
}

/** Packs 0xRRGGBB and alpha 0..255 into ARGB. */
fun argb(rgb: Int, alpha: Int = 255): Int = (alpha shl 24) or (rgb and 0xFFFFFF)

/** Resolves [Role]s to concrete colours. */
data class Palette(
    val background: Int, val body: Int, val fill: Int, val text: Int,
    val pinText: Int, val accent: Int, val wire: Int, val warn: Int,
) {
    /** Returns [c] unchanged unless it is a role. */
    fun resolve(c: Int): Int = when (c) {
        Role.BODY -> body; Role.FILL -> fill; Role.TEXT -> text; Role.PIN_TEXT -> pinText
        Role.ACCENT -> accent; Role.WIRE -> wire; Role.WARN -> warn; else -> c
    }

    companion object {
        /** Warm paper background with maroon symbols and green wires, as in classic EDA tools. */
        val PAPER = Palette(argb(0xFAF7EC), argb(0x8B1E1E), argb(0xFFF8CC), argb(0x1E3A8A),
            argb(0x3B5BA5), argb(0xE67E00), argb(0x0B7A3B), argb(0xD32F2F))
        val DARK = Palette(argb(0x12161A), argb(0xFF8E8E), argb(0x2B2420), argb(0x9DB8FF),
            argb(0x7F9AD6), argb(0xFFB74D), argb(0x62D68F), argb(0xFF6B6B))
    }
}

/** Horizontal text anchor. */
enum class TextAnchor { START, CENTER, END }

/** Backend-neutral drawing primitive. Units are millimetres, y grows downward. */
sealed interface Shape
data class LineShape(val a: Point, val b: Point, val width: Double, val color: Int) : Shape
data class PolyShape(val points: List<Point>, val closed: Boolean, val fill: Int?, val stroke: Int?, val width: Double) : Shape
data class CircleShape(val center: Point, val radius: Double, val fill: Int?, val stroke: Int?, val width: Double) : Shape
/** [rotation] is in degrees, clockwise on screen (multiples of 90 in practice). */
data class TextShape(
    val text: String, val at: Point, val size: Double, val color: Int,
    val anchor: TextAnchor = TextAnchor.CENTER, val bold: Boolean = false, val rotation: Int = 0,
) : Shape

/** Axis aligned rectangle. */
data class Bounds(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
    val width get() = maxX - minX
    val height get() = maxY - minY
    val center get() = Point((minX + maxX) / 2, (minY + maxY) / 2)
    fun expand(m: Double) = Bounds(minX - m, minY - m, maxX + m, maxY + m)
    fun contains(p: Point) = p.x in minX..maxX && p.y in minY..maxY

    /** Bounds of this rectangle after [q] quarter turns about the origin. */
    fun rotate(q: Int): Bounds {
        val c = listOf(Point(minX, minY), Point(maxX, minY), Point(maxX, maxY), Point(minX, maxY)).map { it.rotate(q) }
        return Bounds(c.minOf { it.x }, c.minOf { it.y }, c.maxOf { it.x }, c.maxOf { it.y })
    }

    fun translate(p: Point) = Bounds(minX + p.x, minY + p.y, maxX + p.x, maxY + p.y)
}

/** Bounds of all geometry (text ignored) plus [extra] points. */
fun boundsOf(shapes: List<Shape>, extra: List<Point> = emptyList()): Bounds {
    var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
    fun add(x: Double, y: Double) { x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y) }
    extra.forEach { add(it.x, it.y) }
    for (s in shapes) when (s) {
        is LineShape -> { add(s.a.x, s.a.y); add(s.b.x, s.b.y) }
        is PolyShape -> s.points.forEach { add(it.x, it.y) }
        is CircleShape -> { add(s.center.x - s.radius, s.center.y - s.radius); add(s.center.x + s.radius, s.center.y + s.radius) }
        is TextShape -> Unit
    }
    return if (x0 > x1) Bounds(0.0, 0.0, 0.0, 0.0) else Bounds(x0, y0, x1, y1)
}

/** Rotates by [q] quarter turns about the origin, then moves by [at]. Text stays upright unless [upright] is false. */
fun Shape.placed(q: Int, at: Point, upright: Boolean = true): Shape {
    fun t(p: Point) = p.rotate(q) + at
    return when (this) {
        is LineShape -> copy(a = t(a), b = t(b))
        is PolyShape -> copy(points = points.map(::t))
        is CircleShape -> copy(center = t(center))
        is TextShape -> copy(at = t(this.at), rotation = if (upright) rotation else rotation + 90 * q)
    }
}

/** Replaces every colour through [f]. */
fun Shape.recolor(f: (Int) -> Int): Shape = when (this) {
    is LineShape -> copy(color = f(color))
    is PolyShape -> copy(fill = fill?.let(f), stroke = stroke?.let(f))
    is CircleShape -> copy(fill = fill?.let(f), stroke = stroke?.let(f))
    is TextShape -> copy(color = f(color))
}

/** Points of a rounded rectangle, corners flattened. */
fun roundedRect(x: Double, y: Double, w: Double, h: Double, r: Double, steps: Int = 5): List<Point> {
    val rr = min(r, min(w, h) / 2)
    if (rr <= 0.0) return listOf(Point(x, y), Point(x + w, y), Point(x + w, y + h), Point(x, y + h))
    val out = ArrayList<Point>()
    val corners = listOf(Point(x + w - rr, y + rr) to 270.0, Point(x + w - rr, y + h - rr) to 0.0,
        Point(x + rr, y + h - rr) to 90.0, Point(x + rr, y + rr) to 180.0)
    for ((c, start) in corners) for (i in 0..steps) {
        val a = Math.toRadians(start + 90.0 * i / steps)
        out += Point(c.x + rr * cos(a), c.y + rr * sin(a))
    }
    return out
}

/** Points of a regular polygon approximating a circle. */
fun circlePoints(cx: Double, cy: Double, r: Double, n: Int = 24) =
    (0 until n).map { Point(cx + r * cos(2 * PI * it / n), cy + r * sin(2 * PI * it / n)) }

/** Small builder so art code reads like a drawing script. */
class ShapeList {
    val shapes = ArrayList<Shape>()

    fun line(x1: Double, y1: Double, x2: Double, y2: Double, w: Double = 0.3, c: Int = Role.BODY) {
        shapes += LineShape(Point(x1, y1), Point(x2, y2), w, c)
    }

    fun poly(points: List<Point>, closed: Boolean = false, fill: Int? = null, stroke: Int? = Role.BODY, w: Double = 0.3) {
        shapes += PolyShape(points, closed, fill, stroke, w)
    }

    /** Open polyline from x,y pairs. */
    fun polyline(vararg xy: Double, w: Double = 0.3, c: Int = Role.BODY) = poly(pairs(xy), false, null, c, w)

    /** Closed polygon from x,y pairs. */
    fun polygon(vararg xy: Double, fill: Int? = null, stroke: Int? = Role.BODY, w: Double = 0.3) =
        poly(pairs(xy), true, fill, stroke, w)

    fun rect(x: Double, y: Double, w: Double, h: Double, fill: Int? = null, stroke: Int? = Role.BODY, lw: Double = 0.3, r: Double = 0.0) =
        poly(roundedRect(x, y, w, h, r), true, fill, stroke, lw)

    /** Rectangle given by centre and size. */
    fun box(cx: Double, cy: Double, w: Double, h: Double, fill: Int? = null, stroke: Int? = Role.BODY, lw: Double = 0.3, r: Double = 0.0) =
        rect(cx - w / 2, cy - h / 2, w, h, fill, stroke, lw, r)

    fun circle(cx: Double, cy: Double, r: Double, fill: Int? = null, stroke: Int? = Role.BODY, w: Double = 0.3) {
        shapes += CircleShape(Point(cx, cy), r, fill, stroke, w)
    }

    /** Arc about (cx,cy). Angle 0 is +x; positive sweep runs clockwise on screen. */
    fun arc(cx: Double, cy: Double, r: Double, startDeg: Double, sweepDeg: Double, w: Double = 0.3, c: Int = Role.BODY) {
        val n = max(6, (abs(sweepDeg) / 10).toInt())
        val pts = (0..n).map {
            val a = Math.toRadians(startDeg + sweepDeg * it / n)
            Point(cx + r * cos(a), cy + r * sin(a))
        }
        poly(pts, false, null, c, w)
    }

    /** Filled arrow head whose tip is at (tx,ty) and which points along (dx,dy). */
    fun arrowHead(tx: Double, ty: Double, dx: Double, dy: Double, size: Double = 1.6, c: Int = Role.BODY) {
        val len = sqrt(dx * dx + dy * dy)
        val ux = dx / len; val uy = dy / len
        val bx = tx - ux * size; val by = ty - uy * size
        val hw = size * 0.4
        poly(listOf(Point(tx, ty), Point(bx - uy * hw, by + ux * hw), Point(bx + uy * hw, by - ux * hw)), true, c, null, 0.0)
    }

    /** Line with an arrow head at its end. */
    fun arrow(x1: Double, y1: Double, x2: Double, y2: Double, size: Double = 1.4, w: Double = 0.25) {
        line(x1, y1, x2, y2, w)
        arrowHead(x2, y2, x2 - x1, y2 - y1, size)
    }

    fun text(s: String, x: Double, y: Double, size: Double = 1.5, c: Int = Role.TEXT, anchor: TextAnchor = TextAnchor.CENTER,
             bold: Boolean = false, rot: Int = 0) {
        shapes += TextShape(s, Point(x, y), size, c, anchor, bold, rot)
    }

    private fun pairs(xy: DoubleArray): List<Point> {
        require(xy.size % 2 == 0)
        return (0 until xy.size / 2).map { Point(xy[2 * it], xy[2 * it + 1]) }
    }
}
