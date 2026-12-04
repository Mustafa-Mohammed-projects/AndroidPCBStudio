package com.pcbstudio.engine.render2d

import com.pcbstudio.domain.graphics.*
import com.pcbstudio.domain.model.Component
import com.pcbstudio.domain.model.Point
import com.pcbstudio.engine.schematic.Part
import com.pcbstudio.engine.schematic.Schematic

/** Turns a schematic into drawable shapes (theme roles; resolve with a [Palette]). */
object SchematicScene {
    /** Bounds of a placed part, including its pins. */
    fun partBounds(part: Part, comp: Component): Bounds = comp.symbol.bounds.rotate(part.rotation).translate(part.position)

    /** Finds the part, wire route or label under [p], parts first. Returns its id. */
    fun hit(schematic: Schematic, p: Point, lookup: (String) -> Component?): Long? {
        schematic.parts.reversed().firstOrNull { part ->
            lookup(part.componentId)?.let { partBounds(part, it).expand(0.6).contains(p) } == true
        }?.let { return it.id }
        return schematic.wires.firstOrNull { it.segment.distanceTo(p) < 1.0 }?.id
            ?: schematic.labels.firstOrNull { it.position.distanceTo(p) < 2.0 }?.id
    }

    /**
     * @param selected id of the selected part, wire route or label.
     * @param extraLabels labels that are not stored in the schematic (power ports).
     */
    fun build(schematic: Schematic, lookup: (String) -> Component?, selected: Long? = null,
              extraLabels: List<Pair<String, Point>> = emptyList()): List<Shape> {
        val out = ArrayList<Shape>()
        val selectedGroup = schematic.wires.firstOrNull { it.id == selected }?.group
        for (w in schematic.wires) {
            val sel = selectedGroup != null && w.group == selectedGroup
            out += LineShape(w.segment.a, w.segment.b, w.width ?: 0.3, if (sel) Role.ACCENT else (w.color ?: Role.WIRE))
        }
        for (j in schematic.junctions()) {
            val w = schematic.wires.firstOrNull { it.segment.distanceTo(j) < 1e-6 }
            out += CircleShape(j, maxOf(0.6, (w?.width ?: 0.3) * 1.8), w?.color ?: Role.WIRE, null, 0.0)
        }

        val pinPoints = ArrayList<Point>()
        for (part in schematic.parts) {
            val comp = lookup(part.componentId) ?: continue
            val sel = part.id == selected
            val tint: (Int) -> Int = { c -> if (sel && (c == Role.BODY || c == Role.PIN_TEXT)) Role.ACCENT else c }
            comp.symbol.shapes.forEach { out += it.placed(part.rotation, part.position).recolor(tint) }
            comp.symbol.pins.forEach { pinPoints += part.position + it.offset.rotate(part.rotation) }
            val b = partBounds(part, comp)
            if (sel) out += PolyShape(roundedRect(b.minX - 0.8, b.minY - 0.8, b.width + 1.6, b.height + 1.6, 1.0), true,
                argb(0xFFB300, 28), Role.ACCENT, 0.2)
            if (!part.ref.startsWith("#") && part.note.isNotEmpty()) {
                out += TextShape(part.note, Point(b.center.x, b.maxY + (if (comp.value.isNotEmpty()) 4.6 else 2.0)), 1.4, Role.PIN_TEXT, TextAnchor.CENTER)
            }
            if (!part.ref.startsWith("#")) {
                if (b.width < 12 && b.height > 2 * b.width) {
                    // Thin vertical parts: put the texts beside the part so they do not sit on the wires.
                    out += TextShape(part.ref, Point(b.maxX + 1.2, b.center.y - 1.2), 1.9, Role.TEXT, TextAnchor.START, true)
                    if (comp.value.isNotEmpty()) out += TextShape(comp.value, Point(b.maxX + 1.2, b.center.y + 1.3), 1.6, Role.TEXT, TextAnchor.START)
                } else {
                    out += TextShape(part.ref, Point(b.center.x, b.minY - 1.6), 1.9, Role.TEXT, TextAnchor.CENTER, true)
                    if (comp.value.isNotEmpty()) out += TextShape(comp.value, Point(b.center.x, b.maxY + 2.0), 1.6, Role.TEXT, TextAnchor.CENTER)
                }
            }
        }
        val labelPoints = schematic.labels.map { it.position } + extraLabels.map { it.second }
        for (l in schematic.labels) {
            val sel = l.id == selected
            out += CircleShape(l.position, 0.55, if (sel) Role.ACCENT else Role.WIRE, null, 0.0)
            out += TextShape(l.name, Point(l.position.x + 0.9, l.position.y - 1.1), 1.8, if (sel) Role.ACCENT else Role.TEXT, TextAnchor.START, true)
        }
        // Unconnected pins get a small warning ring, like a design-rule hint.
        for (p in pinPoints) {
            val connected = schematic.wires.any { it.segment.distanceTo(p) < 1e-6 } || labelPoints.any { it.distanceTo(p) < 1e-6 } ||
                pinPoints.count { it.distanceTo(p) < 1e-6 } > 1
            if (!connected) out += CircleShape(p, 0.45, null, Role.WARN, 0.15)
        }
        return out
    }
}
