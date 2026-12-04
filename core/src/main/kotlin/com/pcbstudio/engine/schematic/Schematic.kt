package com.pcbstudio.engine.schematic

import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.model.Segment
import kotlin.math.abs
import kotlin.math.roundToLong

/** Snap grids offered by the editors, in millimetres. */
enum class GridSize(val mm: Double) { G254(2.54), G127(1.27), G0635(0.635) }

/** Snaps [p] to the nearest grid intersection. */
fun snap(p: Point, grid: GridSize): Point =
    Point((p.x / grid.mm).roundToLong() * grid.mm, (p.y / grid.mm).roundToLong() * grid.mm)

private const val EPS = 1e-6
private fun near(a: Point, b: Point) = abs(a.x - b.x) < EPS && abs(a.y - b.y) < EPS

/** A placed symbol instance. */
/** A placed part. [note] is free text the user attaches to it (shown under the symbol). */
data class Part(val id: Long, val componentId: String, val ref: String, val position: Point, val rotation: Int = 0, val note: String = "")

/** A straight wire. Segments created by one drag share a [group] and are deleted together. */
data class Wire(
    val id: Long, val segment: Segment, val group: Long = id,
    /** Literal ARGB colour, or null for the theme's wire colour. */
    val color: Int? = null,
    /** Stroke width in mm, or null for the default. */
    val width: Double? = null,
)

/** Names the net passing through [position]. */
data class NetLabel(val id: Long, val position: Point, val name: String)

/** Immutable schematic sheet. */
data class Schematic(
    val parts: List<Part> = emptyList(),
    val wires: List<Wire> = emptyList(),
    val labels: List<NetLabel> = emptyList(),
) {
    /** An id not used by any part, wire or label. */
    fun freshId(): Long =
        (parts.map { it.id } + wires.map { it.id } + labels.map { it.id }).maxOfOrNull { it }?.plus(1) ?: 1

    /** Adds a part with the next free reference for [prefix] (R1, R2, ...). */
    fun addPart(componentId: String, prefix: String, at: Point): Schematic {
        val used = parts.map { it.ref }.toSet()
        val ref = generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { it !in used }
        return copy(parts = parts + Part(freshId(), componentId, ref, at))
    }

    /** Adds one straight wire; zero-length and duplicate wires are ignored. */
    fun addWire(a: Point, b: Point): Schematic {
        if (near(a, b) || wires.any { (near(it.segment.a, a) && near(it.segment.b, b)) || (near(it.segment.a, b) && near(it.segment.b, a)) }) return this
        return copy(wires = wires + Wire(freshId(), Segment(a, b)))
    }

    /**
     * Adds an orthogonal route from [a] to [b]: one segment when aligned, otherwise two joined at an elbow
     * (horizontal first unless [verticalFirst]).
     */
    fun addRoute(a: Point, b: Point, verticalFirst: Boolean = false, color: Int? = null, width: Double? = null): Schematic {
        if (near(a, b)) return this
        val id = freshId()
        val aligned = abs(a.x - b.x) < EPS || abs(a.y - b.y) < EPS
        val points = if (aligned) listOf(a, b) else listOf(a, if (verticalFirst) Point(a.x, b.y) else Point(b.x, a.y), b)
        val added = points.zipWithNext().mapIndexed { i, (p, q) -> Wire(id + i, Segment(p, q), id, color, width) }
        return copy(wires = wires + added)
    }

    /** Adds a net label. */
    fun addLabel(at: Point, name: String): Schematic = copy(labels = labels + NetLabel(freshId(), at, name))

    fun movePart(id: Long, to: Point): Schematic = copy(parts = parts.map { if (it.id == id) it.copy(position = to) else it })

    /** Sets colour and width for the whole wire route containing [id] (a wire id). Null keeps the default. */
    fun styleWire(id: Long, color: Int?, width: Double?): Schematic {
        val group = wires.firstOrNull { it.id == id }?.group ?: return this
        return copy(wires = wires.map { if (it.group == group) it.copy(color = color, width = width) else it })
    }

    /** Sets the free-text note of a part. */
    fun setNote(id: Long, note: String): Schematic =
        copy(parts = parts.map { if (it.id == id) it.copy(note = note.trim().take(80)) else it })

    /**
     * Why [ref] cannot name part [id], or null when it is fine: it must be 1..12 characters without
     * spaces, must not start with '#' (reserved for power ports) and must be unused.
     */
    fun refError(id: Long, ref: String): String? = when {
        ref.isBlank() -> "empty"
        ref.length > 12 -> "too long"
        ref.any { it.isWhitespace() } -> "spaces"
        ref.startsWith("#") -> "reserved"
        parts.any { it.id != id && it.ref == ref } -> "duplicate"
        else -> null
    }

    fun rotatePart(id: Long): Schematic =
        copy(parts = parts.map { if (it.id == id) it.copy(rotation = (it.rotation + 1) % 4) else it })

    /** Deletes the part or label with this id, or the whole wire route it belongs to. */
    fun delete(id: Long): Schematic {
        val group = wires.firstOrNull { it.id == id }?.group
        return Schematic(parts.filter { it.id != id }, wires.filter { it.id != id && (group == null || it.group != group) },
            labels.filter { it.id != id })
    }

    /** Junction dots: points where three or more wire ends or branches meet. */
    fun junctions(): Set<Point> = wires.flatMap { listOf(it.segment.a, it.segment.b) }.distinct()
        .filter { degree(it) >= 3 }.toSet()

    private fun degree(p: Point): Int {
        var total = 0
        for (w in wires) {
            val s = w.segment
            if (near(s.a, p) || near(s.b, p)) total += 1 else if (s.distanceTo(p) < EPS) total += 2
        }
        return total
    }

    /**
     * Nets that join two differently named labels (for example "VCC" and "5V" drawn on one wire).
     * @return the two names and the position of the first label involved.
     */
    fun labelConflicts(pins: Map<String, Point>): List<Triple<String, String, Point>> {
        val parent = HashMap<String, String>()
        fun find(k: String): String {
            val p = parent.getOrPut(k) { k }
            if (p == k) return k
            return find(p).also { parent[k] = it }
        }
        fun union(a: String, b: String) { parent[find(a)] = find(b) }
        fun touching(p: Point) = wires.filter { it.segment.distanceTo(p) < EPS }
        wires.forEach { w -> listOf(w.segment.a, w.segment.b).forEach { end -> touching(end).forEach { union("w${w.id}", "w${it.id}") } } }
        labels.forEach { l ->
            find("l${l.id}")
            touching(l.position).forEach { union("l${l.id}", "w${it.id}") }
            pins.filterValues { near(it, l.position) }.keys.forEach { union("l${l.id}", "p$it") }
            labels.filter { it.id != l.id && near(it.position, l.position) }.forEach { union("l${l.id}", "l${it.id}") }
        }
        pins.forEach { (key, p) -> touching(p).forEach { union("p$key", "w${it.id}") } }
        return labels.groupBy { find("l${it.id}") }.values.mapNotNull { group ->
            val names = group.map { it.name }.distinct()
            if (names.size > 1) Triple(names[0], names[1], group[0].position) else null
        }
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
        fun touching(p: Point) = wires.filter { it.segment.distanceTo(p) < EPS }

        wires.forEach { w ->
            listOf(w.segment.a, w.segment.b).forEach { end -> touching(end).forEach { union("w${w.id}", "w${it.id}") } }
        }
        pins.forEach { (key, p) ->
            find("p$key")
            touching(p).forEach { union("p$key", "w${it.id}") }
            pins.filterValues { near(it, p) }.keys.forEach { union("p$key", "p$it") }
        }
        labels.forEach { label ->
            touching(label.position).forEach { union("l${label.name}", "w${it.id}") }
            pins.filterValues { near(it, label.position) }.keys.forEach { union("l${label.name}", "p$it") }
        }
        val names = labels.sortedBy { it.name }.associate { find("l${it.name}") to it.name }
        var auto = 0
        return pins.keys.groupBy { find("p$it") }.entries.associate { (root, keys) ->
            (names[root] ?: "N${++auto}") to keys.toSet()
        }
    }
}
