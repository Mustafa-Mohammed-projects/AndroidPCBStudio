package com.pcbstudio.engine.schematic

import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.model.Segment
import kotlin.math.roundToLong

/** Snap grids offered by the editors, in millimetres. */
enum class GridSize(val mm: Double) { G254(2.54), G127(1.27), G0635(0.635) }

/** Snaps [p] to the nearest grid intersection. */
fun snap(p: Point, grid: GridSize): Point =
    Point((p.x / grid.mm).roundToLong() * grid.mm, (p.y / grid.mm).roundToLong() * grid.mm)

/** A placed symbol instance. */
data class Part(val id: Long, val componentId: String, val ref: String, val position: Point, val rotation: Int = 0)

/** A straight wire. */
data class Wire(val id: Long, val segment: Segment)

/** Names the net passing through [position]. */
data class NetLabel(val id: Long, val position: Point, val name: String)

/** Immutable schematic sheet. */
data class Schematic(
    val parts: List<Part> = emptyList(),
    val wires: List<Wire> = emptyList(),
    val labels: List<NetLabel> = emptyList(),
) {
    private fun nextId(): Long =
        (parts.map { it.id } + wires.map { it.id } + labels.map { it.id }).maxOfOrNull { it }?.plus(1) ?: 1

    /** Adds a part with the next free reference for [prefix] (R1, R2, ...). */
    fun addPart(componentId: String, prefix: String, at: Point): Schematic {
        val used = parts.map { it.ref }.toSet()
        val ref = generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { it !in used }
        return copy(parts = parts + Part(nextId(), componentId, ref, at))
    }

    /** Adds a wire; zero-length wires are ignored. */
    fun addWire(a: Point, b: Point): Schematic = if (a == b) this else copy(wires = wires + Wire(nextId(), Segment(a, b)))

    /** Adds a net label. */
    fun addLabel(at: Point, name: String): Schematic = copy(labels = labels + NetLabel(nextId(), at, name))

    fun movePart(id: Long, to: Point): Schematic = copy(parts = parts.map { if (it.id == id) it.copy(position = to) else it })

    fun rotatePart(id: Long): Schematic =
        copy(parts = parts.map { if (it.id == id) it.copy(rotation = (it.rotation + 1) % 4) else it })

    /** Deletes whatever has this id. */
    fun delete(id: Long): Schematic = Schematic(
        parts.filter { it.id != id }, wires.filter { it.id != id }, labels.filter { it.id != id },
    )

    /** Junction dots: points where three or more wire ends or branches meet. */
    fun junctions(): Set<Point> = wires.flatMap { listOf(it.segment.a, it.segment.b) }.distinct()
        .filter { degree(it) >= 3 }.toSet()

    private fun degree(p: Point): Int {
        var total = 0
        for (w in wires) {
            val s = w.segment
            if (s.a == p || s.b == p) total += 1 else if (s.distanceTo(p) < 1e-6) total += 2
        }
        return total
    }

    /**
     * Groups connected pin positions into nets. Wires connect at endpoints and T-junctions, not where
     * they merely cross. Labels with the same name join nets.
     * @param pins pin key (e.g. "R1.1") to sheet position.
     * @return net name to pin keys.
     */
    fun nets(pins: Map<String, Point>): Map<String, Set<String>> {
        val parent = HashMap<String, String>()
        fun find(k: String): String {
            val p = parent.getOrPut(k) { k }
            if (p == k) return k
            return find(p).also { parent[k] = it }
        }
        fun union(a: String, b: String) { parent[find(a)] = find(b) }
        fun touching(p: Point) = wires.filter { it.segment.distanceTo(p) < 1e-6 }

        wires.forEach { w ->
            listOf(w.segment.a, w.segment.b).forEach { end -> touching(end).forEach { union("w${w.id}", "w${it.id}") } }
        }
        pins.forEach { (key, p) ->
            find("p$key")
            touching(p).forEach { union("p$key", "w${it.id}") }
            pins.filterValues { it.distanceTo(p) < 1e-6 }.keys.forEach { union("p$key", "p$it") }
        }
        labels.forEach { label ->
            touching(label.position).forEach { union("l${label.name}", "w${it.id}") }
            pins.filterValues { it.distanceTo(label.position) < 1e-6 }.keys.forEach { union("l${label.name}", "p$it") }
        }
        val names = labels.sortedBy { it.name }.associate { find("l${it.name}") to it.name }
        var auto = 0
        return pins.keys.groupBy { find("p$it") }.entries.associate { (root, keys) ->
            (names[root] ?: "N${++auto}") to keys.toSet()
        }
    }
}
