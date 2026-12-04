package com.pcbstudio.engine.drc

import com.pcbstudio.domain.model.Board
import com.pcbstudio.domain.model.Segment

/** Airwires: the shortest missing connections between the unrouted parts of each net. */
object Ratsnest {
    /** One segment per missing connection, joining the closest pad pair of two disconnected groups. */
    fun compute(board: Board): List<Segment> {
        val items = board.copper()
        val parent = IntArray(items.size) { it }
        fun find(i: Int): Int {
            var r = i
            while (parent[r] != r) r = parent[r]
            var x = i
            while (parent[x] != r) { val n = parent[x]; parent[x] = r; x = n }
            return r
        }
        items.indices.filter { items[it].net != null }.groupBy { items[it].net }.values.forEach { group ->
            for (a in group.indices) for (b in a + 1 until group.size) {
                val i = group[a]; val j = group[b]
                if (items[i].sharesLayer(items[j]) && items[i].gap(items[j]) <= 1e-6) parent[find(i)] = find(j)
            }
        }
        board.unitePours(items) { a, b -> parent[find(a)] = find(b) }
        val out = ArrayList<Segment>()
        // Pads come first in copper(), so pad index equals copper index.
        board.pads.indices.filter { board.pads[it].net != null }.groupBy { board.pads[it].net!! }.values.forEach { ids ->
            val groups = ids.groupBy { find(it) }.values.toMutableList()
            if (groups.size < 2) return@forEach
            val joined = mutableListOf(groups.removeAt(0))
            while (groups.isNotEmpty()) {
                var best: Triple<Double, Int, Int>? = null
                var bestGroup = 0
                for ((gi, g) in groups.withIndex()) for (a in joined.flatten()) for (b in g) {
                    val d = board.pads[a].center.distanceTo(board.pads[b].center)
                    if (best == null || d < best.first) { best = Triple(d, a, b); bestGroup = gi }
                }
                val (_, a, b) = best!!
                out += Segment(board.pads[a].center, board.pads[b].center)
                joined += groups.removeAt(bestGroup)
            }
        }
        return out
    }
}
