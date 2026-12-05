package com.pcbstudio.utils

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.schematic.*

/** Reads and writes the versioned, line-based `.pcbproj` text format (tab separated). */
object ProjectCodec {
    private const val HEADER = "PCBPROJ\t1"

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unesc(s: String): String = Regex("""\\(.)""").replace(s) {
        when (val c = it.groupValues[1]) { "t" -> "\t"; "n" -> "\n"; "r" -> "\r"; else -> c }
    }

    fun encode(d: Design): String = buildString {
        fun line(vararg fields: Any) = appendLine(fields.joinToString("\t") { esc(it.toString()) })
        appendLine(HEADER)
        line("BOARD", d.boardWidth, d.boardHeight, d.copperLayers, d.traceColor ?: "-")
        if (d.outline.size >= 3) line("OUTLINE", *d.outline.flatMap { listOf(it.x, it.y) }.toTypedArray())
        d.schematic.parts.forEach { line("PART", it.id, it.componentId, it.ref, it.position.x, it.position.y, it.rotation, it.note) }
        d.schematic.wires.forEach { line("WIRE", it.id, it.segment.a.x, it.segment.a.y, it.segment.b.x, it.segment.b.y, it.group, it.color ?: "-", it.width ?: "-") }
        d.schematic.labels.forEach { line("LABEL", it.id, it.position.x, it.position.y, it.name) }
        d.layout.forEach { (ref, e) -> line("PLACE", ref, e.at.x, e.at.y, e.rotation) }
        d.traces.forEach { line("TRACE", it.segment.a.x, it.segment.a.y, it.segment.b.x, it.segment.b.y, it.width, it.layer, it.net, it.color ?: "-") }
        d.vias.forEach { line("VIA", it.center.x, it.center.y, it.diameter, it.drill, it.net, it.fromLayer, it.toLayer) }
        d.netRules.filterValues { !it.isDefault }.forEach { (net, r) -> line("NETRULE", net, r.width ?: "-", r.clearance ?: "-") }
        d.pours.forEach { line("POUR", it.layer, it.net, it.clearance ?: "-", if (it.thermal) 1 else 0) }
        d.prices.forEach { (id, v) -> line("PRICE", id, v) }
        d.holes.forEach { line("HOLE", it.center.x, it.center.y, it.drill, it.ring) }
        line("STACK", d.stackup.thickness, d.stackup.copperOz)
    }

    /** @throws IllegalArgumentException for unknown or malformed input. */
    fun decode(text: String): Design {
        val lines = text.lines().filter { it.isNotEmpty() }
        require(lines.firstOrNull() == HEADER) { "Not a PCBPROJ version 1 file" }
        val parts = mutableListOf<Part>()
        val wires = mutableListOf<Wire>()
        val labels = mutableListOf<NetLabel>()
        val layout = LinkedHashMap<String, LayoutEntry>()
        val traces = mutableListOf<Trace>()
        val vias = mutableListOf<Via>()
        var width = 100.0
        var height = 80.0
        var layers = 2
        val netRules = LinkedHashMap<String, NetRule>()
        val pours = mutableListOf<Pour>()
        var stackup = Stackup()
        var outline = emptyList<Point>()
        var traceColor: Int? = null
        val holes = mutableListOf<Hole>()
        val prices = LinkedHashMap<String, Double>()
        for (raw in lines.drop(1)) {
            val f = raw.split('\t').map(::unesc)
            fun d(i: Int): Double = f[i].toDouble().also { require(it.isFinite()) { "Bad number" } }
            fun p(i: Int) = Point(d(i), d(i + 1))
            try {
                when (f[0]) {
                    "BOARD" -> {
                        width = d(1); height = d(2)
                        layers = f.getOrNull(3)?.toInt()?.takeIf { it in Design.LAYER_CHOICES } ?: 2
                        require(width in 1.0..1000.0 && height in 1.0..1000.0) { "Board size out of range" }
                        traceColor = f.getOrNull(4)?.toIntOrNull()?.takeIf { it in 0..0xFFFFFF }
                    }
                    "OUTLINE" -> {
                        require(f.size >= 7 && (f.size - 1) % 2 == 0 && f.size <= 1 + 2 * 512) { "Bad outline" }
                        val pts = (1 until f.size step 2).map { p(it) }
                        outline = if (Outlines.problem(pts) == null) pts else emptyList()
                    }
                    "PART" -> parts += Part(f[1].toLong(), f[2], f[3], p(4), f[6].toInt(), f.getOrNull(7).orEmpty())
                    "WIRE" -> wires += Wire(f[1].toLong(), Segment(p(2), p(4)), f.getOrNull(6)?.toLong() ?: f[1].toLong(),
                        f.getOrNull(7)?.toIntOrNull(), f.getOrNull(8)?.toDoubleOrNull()?.takeIf { it in 0.05..3.0 })
                    "LABEL" -> labels += NetLabel(f[1].toLong(), p(2), f[4])
                    "PLACE" -> layout[f[1]] = LayoutEntry(p(2), f[4].toInt())
                    "TRACE" -> traces += Trace(Segment(p(1), p(3)), d(5), f[6].toInt(), f[7], f.getOrNull(8)?.toIntOrNull()?.takeIf { it in 0..0xFFFFFF })
                    "VIA" -> vias += Via(p(1), d(3), d(4), f[5], f[6].toInt(), f[7].toInt())
                    "NETRULE" -> netRules[f[1]] = NetRule(
                        f.getOrNull(2)?.toDoubleOrNull()?.takeIf { it in 0.05..10.0 },
                        f.getOrNull(3)?.toDoubleOrNull()?.takeIf { it in 0.05..5.0 })
                    "POUR" -> pours += Pour(f[1].toInt(), f[2], f.getOrNull(3)?.toDoubleOrNull()?.takeIf { it in 0.05..5.0 }, f.getOrNull(4) == "1")
                    "PRICE" -> prices[f[1]] = d(2).also { require(it in 0.0..1e6) { "Bad price" } }
                    "HOLE" -> holes += Hole(p(1), d(3).also { require(it in 0.2..20.0) { "Bad drill" } }, d(4).also { require(it in 0.0..40.0) { "Bad ring" } })
                    "STACK" -> stackup = Stackup(d(1).coerceIn(0.4, 4.0), d(2).coerceIn(0.25, 4.0))
                    else -> throw IllegalArgumentException("Unknown record ${f[0]}")
                }
            } catch (e: IndexOutOfBoundsException) {
                throw IllegalArgumentException("Truncated record: ${f[0]}", e)
            }
        }
        return Design(Schematic(parts, wires, labels), layout, traces, vias, width, height, layers,
            netRules, pours.filter { it.layer in 0 until maxOf(2, layers) }, stackup, outline, traceColor, holes, prices)
    }
}
