package com.pcbstudio.engine.render2d

import com.pcbstudio.domain.graphics.*
import com.pcbstudio.domain.model.Board
import com.pcbstudio.domain.model.BodyShape
import com.pcbstudio.domain.model.Category
import com.pcbstudio.domain.model.PadShape
import com.pcbstudio.domain.model.Point
import com.pcbstudio.engine.pour.PourGeometry
import com.pcbstudio.engine.drc.Ratsnest
import com.pcbstudio.engine.gerber.Placement
import kotlin.math.max
import kotlin.math.min

/** Builds the drawable board: photo-like [ViewMode.REALISTIC] or the plain editing [ViewMode.LAYOUT]. */
object PcbScene {
    private fun c(rgb: Int, a: Int = 255) = argb(rgb, a)

    private fun mix(a: Int, b: Int, t: Double): Int {
        fun ch(s: Int) = ((a shr s and 255) * (1 - t) + (b shr s and 255) * t).toInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Body art relies on default arguments that carry schematic roles; PCB art must not inherit them. */
    private fun noRoles(s: Shape): Shape = when (s) {
        is PolyShape -> if (s.stroke != null && Role.isRole(s.stroke)) s.copy(stroke = null) else s
        is CircleShape -> if (s.stroke != null && Role.isRole(s.stroke)) s.copy(stroke = null) else s
        else -> s
    }

    /**
     * @param title silkscreen title (project name).
     * @param violations DRC locations to mark.
     * @param selectedRef part to highlight.
     */
    fun build(board: Board, parts: List<Placement>, style: PcbStyle, title: String = "",
              violations: List<Point> = emptyList(), selectedRef: String? = null): List<Shape> {
        val out = ArrayList<Shape>()
        val real = style.mode == ViewMode.REALISTIC
        val w = board.width; val h = board.height
        val mask = style.color.mask
        val poly = board.polygon

        // Board body (any outline polygon).
        if (real) {
            out += PolyShape(poly.map { Point(it.x + 0.9, it.y + 1.1) }, true, c(0x000000, 70), null, 0.0)
            out += PolyShape(poly, true, c(mask), c(style.color.edge), 0.24)
        } else {
            out += PolyShape(poly, true, c(0x12281F), c(0xE0C060), 0.25)
        }

        // Copper: bottom first (ghosted), then top.
        fun traceColor(layer: Int): Int = if (real) c(style.color.trace, if (layer == 0) 255 else 90)
        else when (layer) { 0 -> c(0xE0504A, 235); board.copperLayers - 1 -> c(0x4A90E0, 200); 1 -> c(0xE0C040, 170); else -> c(0x40C0A0, 170) }
        val layers = (0 until board.copperLayers).filter { real.not() || it == 0 || it == board.copperLayers - 1 }.sortedDescending()
        for (layer in layers) {
            if ((layer == 0 && !style.showTop) || (layer == board.copperLayers - 1 && !style.showBottom)) continue
            for (pour in board.pours.filter { it.layer == layer }) {
                val base = if (real) c(board.traceColor ?: style.color.trace, if (layer == 0) 215 else 80) else traceColor(layer).let { (it and 0xFFFFFF) or (110 shl 24) }
                out += PolyShape(poly, true, base, null, 0.0)
                val gap = c(if (real) mask else 0x12281F)
                val clr = board.clearanceOf(pour)
                // Keep the pour away from the board edge: a wide gap-coloured stroke along every edge.
                for (i in poly.indices) out += LineShape(poly[i], poly[(i + 1) % poly.size], 2 * board.rules.edgeClearance, gap)
                for (p in board.pads.filter { pour.clears(it.net) && it.isOn(layer) }) out += CircleShape(p.center, p.radius + clr, gap, null, 0.0)
                for (v in board.vias.filter { pour.clears(it.net) && it.isOn(layer) }) out += CircleShape(v.center, v.diameter / 2 + clr, gap, null, 0.0)
                for (t in board.traces.filter { pour.clears(it.net) && it.layer == layer }) out += LineShape(t.segment.a, t.segment.b, t.width + 2 * clr, gap)
                for (b in PourGeometry.islands(board, pour)) out += PolyShape(b.corners, true, gap, null, 0.0)
                for (th in PourGeometry.thermals(board, pour)) {
                    out += CircleShape(th.center, th.clearRadius, gap, null, 0.0)
                    for (s in th.spokes) out += LineShape(s.a, s.b, th.spokeWidth, base)
                }
            }
            for (t in board.traces.filter { it.layer == layer }) {
                if (real && layer == 0) out += LineShape(t.segment.a, t.segment.b, t.width + 0.14, c(0x000000, 70))
                val own = if (real) (t.color ?: board.traceColor)?.let { c(it, if (layer == 0) 255 else 90) } else null
                out += LineShape(t.segment.a, t.segment.b, t.width, own ?: traceColor(layer))
                if (real && layer == 0) out += LineShape(Point(t.segment.a.x - 0.03, t.segment.a.y - 0.03), Point(t.segment.b.x - 0.03, t.segment.b.y - 0.03), t.width * 0.28, c(0xFFFFFF, 55))
            }
        }
        val finish = style.finish
        for (v in board.vias) {
            out += CircleShape(v.center, v.diameter / 2 + (if (real) 0.05 else 0.0), c(finish.base), c(mix(finish.base, 0, 0.35)), 0.06)
            out += CircleShape(v.center, v.drill / 2, c(0x15171A), null, 0.0)
        }
        for (p in board.pads) {
            if (!p.isThroughHole && ((p.layer == 0 && !style.showTop) || (p.layer != 0 && !style.showBottom))) continue
            val half = p.diameter / 2
            if (p.npth) {
                out += CircleShape(p.center, half, c(0x15171A), c(mix(finish.base, 0, 0.5), 160), 0.08)
                continue
            }
            if (p.shape == PadShape.RECT) {
                out += PolyShape(roundedRect(p.center.x - half, p.center.y - half, p.diameter, p.diameter, p.diameter * 0.14, 3), true, c(finish.base), c(mix(finish.base, 0, 0.35)), 0.05)
                out += PolyShape(roundedRect(p.center.x - half * 0.72, p.center.y - half * 0.72, p.diameter * 0.5, p.diameter * 0.5, p.diameter * 0.08, 2), true, c(finish.light, 120), null, 0.0)
            } else {
                out += CircleShape(p.center, half, c(finish.base), c(mix(finish.base, 0, 0.35)), 0.05)
                out += CircleShape(p.center, half * 0.78, null, c(finish.light, 150), 0.08)
            }
            if (p.isThroughHole) out += CircleShape(p.center, p.drill / 2, c(0x15171A), null, 0.0)
        }

        // Silkscreen.
        val silk = c(style.color.silk, if (real) 240 else 200)
        val lookup = parts.associateBy { it.ref }
        if (style.showSilk) {
            for (part in parts) {
                val fp = part.component.footprint
                val b = Bounds(-fp.bodyWidth / 2 - 0.3, -fp.bodyDepth / 2 - 0.3, fp.bodyWidth / 2 + 0.3, fp.bodyDepth / 2 + 0.3)
                val rot = b.rotate(part.rotation)
                val sl = ShapeList()
                if (BodyArt.isChip(fp.name)) {
                    sl.line(b.minX + 0.4, b.minY, b.maxX - 0.4, b.minY, 0.15, silk); sl.line(b.minX + 0.4, b.maxY, b.maxX - 0.4, b.maxY, 0.15, silk)
                } else sl.poly(roundedRect(b.minX, b.minY, b.width, b.height, 0.3), true, null, silk, 0.15)
                val first = fp.pads.firstOrNull()
                if (first != null && part.component.category != Category.RESISTOR && fp.pads.size > 2) {
                    sl.circle(first.offset.x - (if (fp.pads.map { it.offset.y }.distinct().size > 1) 1.6 else 0.0), first.offset.y + (if (fp.pads.map { it.offset.y }.distinct().size > 1) 0.0 else 1.9) * (if (first.offset.y > 0) 1.0 else 1.0),
                        0.3, silk, null, 0.0)
                }
                if (first != null && part.component.pinNamesProvided && part.component.symbol.pins.firstOrNull()?.name == "+") {
                    sl.text("+", first.offset.x - 0.2, first.offset.y - first.diameter * 0.9 - 0.4, 1.4, silk, bold = true)
                }
                sl.shapes.forEach { out += it.placed(part.rotation, part.at, upright = false) }
                val cx = part.at.x
                // Axial parts have pads beyond the body, so keep the label clear of them too.
                val padTop = fp.pads.minOfOrNull { (part.at + it.offset.rotate(part.rotation)).y - it.diameter / 2 } ?: Double.MAX_VALUE
                val top = min(part.at.y + rot.minY, padTop) 
                if (!part.ref.startsWith("#")) out += TextShape(part.ref, Point(cx, top - 0.9), 1.5, silk, TextAnchor.CENTER, true)
            }
            if (title.isNotBlank()) out += TextShape(title.take(40), Point(2.0, h - 1.9), 1.7, silk, TextAnchor.START, true)
            out += TextShape("AndroidPCBStudio", Point(w - 2.0, h - 1.9), 1.1, c(style.color.silk, 150), TextAnchor.END)
        }

        // Component bodies.
        if (real && style.showComponents) {
            for (part in parts) {
                val fp = part.component.footprint
                val rb = Bounds(-fp.bodyWidth / 2, -fp.bodyDepth / 2, fp.bodyWidth / 2, fp.bodyDepth / 2).rotate(part.rotation)
                val cyl = part.component.model3d.shape == BodyShape.CYLINDER
                if (cyl) out += CircleShape(Point(part.at.x + 0.45, part.at.y + 0.5), rb.width / 2, c(0x000000, 70), null, 0.0)
                else out += PolyShape(roundedRect(part.at.x + rb.minX + 0.4, part.at.y + rb.minY + 0.45, rb.width, rb.height, 0.3), true, c(0x000000, 70), null, 0.0)
            }
            for (part in parts) {
                val sl = ShapeList()
                BodyArt.draw(part.component, sl)
                sl.shapes.forEach { out += noRoles(it).placed(part.rotation, part.at, upright = false) }
            }
        } else if (!real) {
            for (part in parts) for (p in part.component.footprint.pads) {
                val pos = part.at + p.offset.rotate(part.rotation)
                out += TextShape(p.number, pos, min(1.0, p.diameter * 0.55), c(0x101010), TextAnchor.CENTER, true)
            }
        }

        if (style.showRatsnest) for (r in Ratsnest.compute(board)) out += LineShape(r.a, r.b, 0.15, c(0xFFE066, if (real) 170 else 230))

        selectedRef?.let { ref ->
            lookup[ref]?.let { part ->
                val fp = part.component.footprint
                val b = Bounds(-fp.bodyWidth / 2 - 0.9, -fp.bodyDepth / 2 - 0.9, fp.bodyWidth / 2 + 0.9, fp.bodyDepth / 2 + 0.9).rotate(part.rotation).translate(part.at)
                out += PolyShape(roundedRect(b.minX, b.minY, b.width, b.height, 0.8), true, c(0xFFB300, 36), c(0xFFB300), 0.18)
            }
        }
        for (v in violations) {
            out += CircleShape(v, 1.0, c(0xFFEB3B, 70), c(0xFF1744), 0.18)
        }
        return out
    }
}

