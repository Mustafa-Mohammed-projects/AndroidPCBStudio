package com.pcbstudio.engine.autorouter

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.drc.Copper
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Routing outcome. [failed] lists nets for which at least one connection could not be made. */
data class RouteResult(val board: Board, val failed: Set<String>) {
    val isComplete: Boolean get() = failed.isEmpty()
}

/**
 * Multi-layer grid router: 8-way A* with through vias, plus rip-up and reroute.
 *
 * Rip-up strategy: when a net fails, all routing is discarded and the failed nets are moved to the
 * front of the queue. This is repeated up to [maxPasses] times and the best attempt is returned.
 * Existing traces and vias on the input board are kept as fixed obstacles.
 *
 * @param grid cell size in mm.
 */
class Autorouter(
    private val grid: Double = 0.25,
    private val viaCost: Double = 8.0,
    private val maxPasses: Int = 8,
) {
    private data class Node(val x: Int, val y: Int, val layer: Int)
    private class Entry(val node: Node, val f: Double, val g: Double)

    /** Routes every net that has two or more pads. [isCancelled] is polled during search. */
    fun route(board: Board, isCancelled: () -> Boolean = { false }): RouteResult {
        val nets = board.pads.filter { it.net != null }.groupBy { it.net!! }.filterValues { it.size > 1 }
        var order = nets.keys.sortedBy { span(nets.getValue(it)) }
        var best: RouteResult? = null
        val tried = HashSet<List<String>>()
        var pass = 0
        while (pass++ < maxPasses && tried.add(order) && !isCancelled()) {
            var current = board
            val failed = LinkedHashSet<String>()
            for (net in order) {
                val (next, ok) = routeNet(current, net, nets.getValue(net), isCancelled)
                current = next
                if (!ok) failed += net
            }
            if (best == null || failed.size < best.failed.size) best = RouteResult(current, failed)
            if (failed.isEmpty()) break
            order = failed.toList() + order.filter { it !in failed }
        }
        return best ?: RouteResult(board, nets.keys)
    }

    private fun span(pads: List<Pad>): Double =
        (pads.maxOf { it.center.x } - pads.minOf { it.center.x }) +
            (pads.maxOf { it.center.y } - pads.minOf { it.center.y })

    /**
     * Pads of [net] grouped by existing copper: pads already joined by traces, vias or a pour of this net form one
     * group, so kept (manual) routing is reused instead of duplicated.
     */
    private fun padGroups(board: Board, net: String, pads: List<Pad>): List<List<Pad>> {
        val all = (0 until board.copperLayers).toSet()
        val items = pads.map { Copper(Segment(it.center, it.center), it.radius, net, all.filter { l -> it.isOn(l) }.toSet(), "pad") } +
            board.traces.filter { it.net == net }.map { Copper(it.segment, it.width / 2, net, setOf(it.layer), "trace") } +
            board.vias.filter { it.net == net }.map { v -> Copper(Segment(v.center, v.center), v.diameter / 2, net, all.filter { v.isOn(it) }.toSet(), "via") }
        val parent = IntArray(items.size) { it }
        fun find(i: Int): Int { var r = i; while (parent[r] != r) r = parent[r]; return r }
        fun union(a: Int, b: Int) { parent[find(a)] = find(b) }
        for (i in items.indices) for (j in i + 1 until items.size) {
            if (items[i].sharesLayer(items[j]) && items[i].gap(items[j]) <= 1e-6) union(i, j)
        }
        board.pours.filter { it.net == net }.forEach { pour ->
            val on = items.indices.filter { pour.layer in items[it].layers }
            on.zipWithNext().forEach { (a, b) -> union(a, b) }
        }
        return pads.indices.groupBy { find(it) }.values.map { ids -> ids.map { pads[it] } }
    }

    private fun routeNet(board: Board, net: String, pads: List<Pad>, cancelled: () -> Boolean): Pair<Board, Boolean> {
        var current = board
        val groups = padGroups(board, net, pads).toMutableList()
        // Start from the biggest group, then always attach the group closest to the connected tree (Prim).
        val connected = groups.removeAt(groups.indices.maxByOrNull { groups[it].size } ?: 0).toMutableList()
        var ok = true
        while (groups.isNotEmpty()) {
            var best: Triple<Double, Pad, Pad>? = null
            var bestGroup = 0
            for ((gi, g) in groups.withIndex()) for (c in connected) for (t in g) {
                val d = c.center.distanceTo(t.center)
                if (best == null || d < best.first) { best = Triple(d, c, t); bestGroup = gi }
            }
            val (_, from, to) = best!!
            val group = groups.removeAt(bestGroup)
            val path = search(current, net, from, to, cancelled)
            if (path == null) ok = false else {
                current = apply(current, net, from, to, path)
                connected += group
            }
        }
        return current to ok
    }

    private fun search(board: Board, net: String, from: Pad, to: Pad, cancelled: () -> Boolean): List<Node>? {
        val cols = floor(board.width / grid).toInt() + 1
        val rows = floor(board.height / grid).toInt() + 1
        val layers = board.copperLayers
        val usable = if (board.singleSided) listOf(layers - 1) else (0 until layers).toList()
        val traceBlocked = obstacles(board, net, cols, rows, board.widthOf(net) / 2)
        val viaBlocked = obstacles(board, net, cols, rows, board.rules.viaDiameter / 2)

        fun cell(p: Point, layer: Int) = Node(
            Math.round(p.x / grid).toInt().coerceIn(0, cols - 1),
            Math.round(p.y / grid).toInt().coerceIn(0, rows - 1),
            layer,
        )
        val starts = usable.filter { from.isOn(it) }.map { cell(from.center, it) }
        val goals = usable.filter { to.isOn(it) }.map { cell(to.center, it) }.toSet()
        if (starts.isEmpty() || goals.isEmpty()) return null
        val goal = goals.first()

        fun heuristic(n: Node): Double {
            val dx = abs(n.x - goal.x)
            val dy = abs(n.y - goal.y)
            return max(dx, dy) + (sqrt(2.0) - 1) * min(dx, dy)
        }

        val open = PriorityQueue<Entry>(compareBy { it.f })
        val cost = HashMap<Node, Double>()
        val parent = HashMap<Node, Node>()
        starts.forEach { cost[it] = 0.0; open += Entry(it, heuristic(it), 0.0) }
        var steps = 0

        while (open.isNotEmpty()) {
            if (++steps % 2048 == 0 && cancelled()) return null
            val entry = open.poll()
            val n = entry.node
            if (entry.g > cost.getValue(n)) continue
            if (n in goals) return generateSequence(n) { parent[it] }.toList().asReversed()

            fun relax(next: Node, step: Double) {
                val g = entry.g + step
                if (g < (cost[next] ?: Double.MAX_VALUE)) {
                    cost[next] = g
                    parent[next] = n
                    open += Entry(next, g + heuristic(next), g)
                }
            }
            for (dx in -1..1) for (dy in -1..1) {
                if (dx == 0 && dy == 0) continue
                val x = n.x + dx
                val y = n.y + dy
                if (x !in 0 until cols || y !in 0 until rows || traceBlocked[n.layer][y * cols + x]) continue
                // Prefer straight runs: a small penalty for changing direction.
                val prev = parent[n]
                val turn = if (prev != null && (n.x - prev.x != dx || n.y - prev.y != dy)) 0.05 else 0.0
                relax(Node(x, y, n.layer), (if (dx != 0 && dy != 0) sqrt(2.0) else 1.0) + turn)
            }
            val index = n.y * cols + n.x
            if (usable.size > 1 && (0 until layers).none { viaBlocked[it][index] }) {
                for (l in usable) if (l != n.layer) relax(Node(n.x, n.y, l), viaCost)
            }
        }
        return null
    }

    private var edgeFor: List<Point>? = null
    private var edgeGrid: DoubleArray? = null

    /** Signed distance of every grid cell to the outline (cached per outline; polygon boards only). */
    private fun edgeDistances(board: Board, cols: Int, rows: Int): DoubleArray {
        val cached = edgeGrid
        if (cached != null && edgeFor === board.outline && cached.size == cols * rows) return cached
        val grid = DoubleArray(cols * rows)
        for (y in 0 until rows) for (x in 0 until cols) grid[y * cols + x] = board.edgeDistance(Point(x * this.grid, y * this.grid))
        edgeFor = board.outline; edgeGrid = grid
        return grid
    }

    /** Rasterises foreign copper and the board edge, inflated by [half] plus clearance. */
    private fun obstacles(board: Board, net: String, cols: Int, rows: Int, half: Double): Array<BooleanArray> {
        val rules = board.rules
        val map = Array(board.copperLayers) { BooleanArray(cols * rows) }
        val margin = rules.edgeClearance + half
        val rectangle = board.outline.size < 3
        val edge = if (rectangle) null else edgeDistances(board, cols, rows)
        for (y in 0 until rows) for (x in 0 until cols) {
            val px = x * grid
            val py = y * grid
            val blocked = if (edge == null) px < margin || py < margin || px > board.width - margin || py > board.height - margin
            else edge[y * cols + x] < margin
            if (blocked) map.forEach { it[y * cols + x] = true }
        }
        // Sampling between cells can cut a corner by up to this much, so inflate obstacles by it.
        val slack = grid * 0.36

        fun stamp(shape: Segment, radius: Double, layer: Int, other: String?) {
            val r = radius + half + board.clearanceBetween(net, other) + slack
            val x0 = max(0, floor((min(shape.a.x, shape.b.x) - r) / grid).toInt())
            val x1 = min(cols - 1, ceil((max(shape.a.x, shape.b.x) + r) / grid).toInt())
            val y0 = max(0, floor((min(shape.a.y, shape.b.y) - r) / grid).toInt())
            val y1 = min(rows - 1, ceil((max(shape.a.y, shape.b.y) + r) / grid).toInt())
            for (y in y0..y1) for (x in x0..x1) {
                if (shape.distanceTo(Point(x * grid, y * grid)) < r) map[layer][y * cols + x] = true
            }
        }
        for (l in 0 until board.copperLayers) {
            board.pads.filter { it.net != net && it.isOn(l) }
                .forEach { stamp(Segment(it.center, it.center), it.radius, l, it.net) }
            board.traces.filter { it.net != net && it.layer == l }
                .forEach { stamp(it.segment, it.width / 2, l, it.net) }
            board.vias.filter { it.net != net && it.isOn(l) }
                .forEach { stamp(Segment(it.center, it.center), it.diameter / 2, l, it.net) }
        }
        return map
    }

    /** Converts a cell path into merged traces and vias, snapping the ends onto the pad centres. */
    private fun apply(board: Board, net: String, from: Pad, to: Pad, path: List<Node>): Board {
        val rules = board.rules
        val points = path.mapIndexed { i, n ->
            when (i) {
                0 -> from.center
                path.lastIndex -> to.center
                else -> Point(n.x * grid, n.y * grid)
            }
        }
        val traces = mutableListOf<Trace>()
        val vias = mutableListOf<Via>()
        var start = 0
        for (i in 1 until path.size) {
            val layerChange = path[i].layer != path[i - 1].layer
            if (layerChange) {
                vias += Via(points[i], rules.viaDiameter, rules.viaDrill, net, 0, board.copperLayers - 1)
                start = i
                continue
            }
            val isCorner = i == path.lastIndex || path[i + 1].layer != path[i].layer ||
                !collinear(points[start], points[i], points[i + 1])
            if (isCorner) {
                if (points[start] != points[i]) {
                    traces += Trace(Segment(points[start], points[i]), board.widthOf(net), path[i].layer, net)
                }
                start = i
            }
        }
        if (path.size == 1) traces += Trace(Segment(from.center, to.center), board.widthOf(net), path[0].layer, net)
        return board.copy(traces = board.traces + traces, vias = board.vias + vias)
    }

    private fun collinear(a: Point, b: Point, c: Point): Boolean {
        val cross = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        val dot = (b.x - a.x) * (c.x - b.x) + (b.y - a.y) * (c.y - b.y)
        return abs(cross) < 1e-9 && dot > 0
    }
}
