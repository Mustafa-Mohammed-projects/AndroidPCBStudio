package com.pcbstudio.engine.drc

import com.pcbstudio.domain.model.*

/** Kind of design rule violation. */
enum class ViolationType { SHORT, CLEARANCE, TRACE_WIDTH, DRILL, ANNULAR_RING, EDGE, UNCONNECTED, HOLE_SPACING, SILK }

/** One DRC finding located at [at]. */
data class Violation(val type: ViolationType, val message: String, val at: Point)

/** Plugin point: add a rule by implementing this and passing it to [DesignRuleChecker]. */
fun interface DrcRule {
    /** Returns all violations of this rule on [board]. */
    fun check(board: Board): List<Violation>
}

/** A copper item reduced to a thick segment, which unifies pads, traces and vias. */
internal data class Copper(
    val shape: Segment,
    val radius: Double,
    val net: String?,
    val layers: Set<Int>,
    val label: String,
) {
    fun gap(o: Copper): Double = shape.distanceTo(o.shape) - radius - o.radius
    fun sharesLayer(o: Copper): Boolean = layers.any { it in o.layers }
}

internal fun Board.copper(): List<Copper> {
    val all = (0 until copperLayers).toSet()
    return pads.map { p ->
        Copper(Segment(p.center, p.center), p.radius, p.net, all.filter { p.isOn(it) }.toSet(), "pad ${p.id}")
    } + traces.map { Copper(it.segment, it.width / 2, it.net, setOf(it.layer), "trace ${it.net}") } +
        vias.map { v ->
            Copper(Segment(v.center, v.center), v.diameter / 2, v.net, all.filter { v.isOn(it) }.toSet(), "via ${v.net}")
        }
}

/** Joins every item of a poured net that has copper on the pour layer, because the pour connects them. */
internal fun Board.unitePours(items: List<Copper>, union: (Int, Int) -> Unit) {
    for (pour in pours) {
        items.indices.filter { items[it].net == pour.net && pour.layer in items[it].layers }.zipWithNext().forEach { (a, b) -> union(a, b) }
    }
}

/** Shorts and copper-to-copper clearance. Net classes can raise the clearance of a net. */
val clearanceRule = DrcRule { board ->
    val items = board.copper().sortedBy { minOf(it.shape.a.x, it.shape.b.x) - it.radius }
    val out = mutableListOf<Violation>()
    val maxClearance = maxOf(board.rules.clearance, board.netRules.values.maxOfOrNull { it.clearance ?: 0.0 } ?: 0.0)
    for (i in items.indices) {
        val a = items[i]
        val reach = maxOf(a.shape.a.x, a.shape.b.x) + a.radius + maxClearance
        for (j in i + 1 until items.size) {
            val b = items[j]
            // Sweep and prune: later items start even further right.
            if (minOf(b.shape.a.x, b.shape.b.x) - b.radius > reach) break
            if ((a.net != null && a.net == b.net) || !a.sharesLayer(b)) continue
            val gap = a.gap(b)
            if (gap < board.clearanceBetween(a.net, b.net) - 1e-6) {
                val type = if (gap <= 0) ViolationType.SHORT else ViolationType.CLEARANCE
                out += Violation(type, "${a.label} / ${b.label}: gap %.3f mm".format(java.util.Locale.US, gap), a.shape.a)
            }
        }
    }
    out
}

/** Minimum trace width, drill size and annular ring. */
val manufacturingRule = DrcRule { board ->
    val r = board.rules
    val out = mutableListOf<Violation>()
    board.traces.filter { it.width < r.minTraceWidth - 1e-9 }.forEach {
        out += Violation(ViolationType.TRACE_WIDTH, "trace ${it.net} too narrow", it.segment.a)
    }
    val holes = board.pads.filter { it.isThroughHole && !it.npth }.map { Triple(it.center, it.drill, it.diameter) } +
        board.vias.map { Triple(it.center, it.drill, it.diameter) }
    for ((at, drill, diameter) in holes) {
        if (drill < r.minDrill - 1e-9) out += Violation(ViolationType.DRILL, "drill too small", at)
        if ((diameter - drill) / 2 < r.minAnnularRing - 1e-9) {
            out += Violation(ViolationType.ANNULAR_RING, "annular ring too thin", at)
        }
    }
    out
}

/** Copper must stay inside the outline by the edge clearance. */
val edgeRule = DrcRule { board ->
    board.copper().filter { c ->
        listOf(c.shape.a, c.shape.b).any { p ->
            val m = board.edgeDistance(p) - c.radius
            m < board.rules.edgeClearance - 1e-6
        }
    }.map { Violation(ViolationType.EDGE, "${it.label} too close to board edge", it.shape.a) }
}

/** Drilled holes (pads, vias, mounting holes) need at least 0.25 mm of material between them. */
val holeSpacingRule = DrcRule { board ->
    val holes = board.pads.filter { it.isThroughHole }.map { it.center to it.drill } + board.vias.map { it.center to it.drill }
    val out = mutableListOf<Violation>()
    for (i in holes.indices) for (j in i + 1 until holes.size) {
        val wall = holes[i].first.distanceTo(holes[j].first) - (holes[i].second + holes[j].second) / 2
        if (wall < 0.25 - 1e-6) out += Violation(ViolationType.HOLE_SPACING, "holes too close: %.3f mm of material".format(java.util.Locale.US, wall), holes[i].first)
    }
    out
}

/** Every pad of a net must be joined by touching same-net copper (union-find). */
val connectivityRule = DrcRule { board ->
    val items = board.copper()
    val parent = IntArray(items.size) { it }
    fun find(i: Int): Int {
        if (parent[i] != i) parent[i] = find(parent[i])
        return parent[i]
    }
    items.indices.filter { items[it].net != null }.groupBy { items[it].net }.values.forEach { group ->
        for (i in group) for (j in group) {
            if (i < j && items[i].sharesLayer(items[j]) && items[i].gap(items[j]) <= 1e-6) {
                parent[find(i)] = find(j)
            }
        }
    }
    board.unitePours(items) { a, b -> parent[find(a)] = find(b) }
    // Pads come first in copper(), so pad index equals copper index.
    board.pads.indices.filter { board.pads[it].net != null }.groupBy { board.pads[it].net!! }
        .filter { (_, ids) -> ids.map { find(it) }.distinct().size > 1 }
        .map { (net, ids) -> Violation(ViolationType.UNCONNECTED, "net $net is not fully routed", board.pads[ids[0]].center) }
}

/** Runs a set of rules over a board. */
class DesignRuleChecker(
    private val rules: List<DrcRule> = listOf(clearanceRule, manufacturingRule, edgeRule, connectivityRule, holeSpacingRule),
) {
    /** Returns every violation found. */
    fun check(board: Board): List<Violation> = rules.flatMap { it.check(board) }
}
