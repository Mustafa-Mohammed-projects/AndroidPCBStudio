package com.pcbstudio.engine.gerber

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.pour.PourGeometry
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Exports RS-274X (format 4.6, millimetres) and Excellon drill files: copper (with pours), solder mask, paste,
 * silkscreen, board outline, drills and a stack-up note.
 * Pours are written as a dark region with clear-polarity gaps; islands are removed and thermal relief is optional.
 * Silkscreen outlines skip pad areas, but text is not clipped. Always inspect the output in a Gerber viewer
 * before ordering boards.
 */
class GerberExporter {
    /** Returns file name to content for the whole fabrication set. */
    fun export(board: Board, name: String = "board", parts: List<Placement> = emptyList(), title: String = ""): Map<String, String> {
        val files = LinkedHashMap<String, String>()
        for (l in 0 until board.copperLayers) {
            val suffix = when (l) {
                0 -> "F_Cu.gtl"
                board.copperLayers - 1 -> "B_Cu.gbl"
                else -> "In${l}_Cu.g$l"
            }
            files["$name-$suffix"] = copper(board, l)
        }
        files["$name-F_Mask.gts"] = mask(board, 0)
        files["$name-B_Mask.gbs"] = mask(board, board.copperLayers - 1)
        files["$name-F_Paste.gtp"] = paste(board, 0)
        files["$name-B_Paste.gbp"] = paste(board, board.copperLayers - 1)
        files["$name-F_Silk.gto"] = silk(board, parts, false, title)
        files["$name-B_Silk.gbo"] = silk(board, parts, true, title)
        files["$name-Edge_Cuts.gm1"] = outline(board)
        files["$name-stackup.txt"] = stackup(board)
        val through = board.vias.filter { it.type(board.copperLayers) == ViaType.THROUGH }
        files["$name-PTH.drl"] = drill(
            board.pads.filter { it.isThroughHole && !it.npth }.map { it.drill to it.center } + through.map { it.drill to it.center },
        )
        board.pads.filter { it.npth }.takeIf { it.isNotEmpty() }?.let { holes ->
            files["$name-NPTH.drl"] = drill(holes.map { it.drill to it.center })
        }
        // Blind and buried vias need one drill file per layer pair.
        (board.vias - through.toSet()).groupBy { it.fromLayer to it.toLayer }.forEach { (pair, vias) ->
            files["$name-via-L${pair.first + 1}-L${pair.second + 1}.drl"] = drill(vias.map { it.drill to it.center })
        }
        return files
    }

    private fun num(v: Double): String = (v * 1_000_000).roundToLong().toString()
    private fun xy(p: Point) = "X${num(p.x)}Y${num(p.y)}"
    private fun mm(v: Double) = String.format(Locale.US, "%.6f", v)
    private fun padSpec(shape: PadShape, d: Double) = if (shape == PadShape.RECT) "R,${mm(d)}X${mm(d)}" else "C,${mm(d)}"

    private class Apertures {
        val codes = LinkedHashMap<String, Int>()
        fun code(spec: String): Int = codes.getOrPut(spec) { 10 + codes.size }
    }

    private fun document(function: String, apertures: Apertures, body: String): String = buildString {
        appendLine("%TF.GenerationSoftware,AndroidPCBStudio,AndroidPCBStudio,1.0*%")
        appendLine("%TF.FileFunction,$function*%")
        appendLine("%FSLAX46Y46*%")
        appendLine("%MOMM*%")
        apertures.codes.forEach { (spec, c) -> appendLine("%ADD$c$spec*%") }
        appendLine("%LPD*%")
        appendLine("G01*")
        append(body)
        appendLine("M02*")
    }

    private fun copper(board: Board, layer: Int): String {
        val ap = Apertures()
        val body = buildString {
            for (pour in board.pours.filter { it.layer == layer }) append(pour(board, pour, ap))
            board.traces.filter { it.layer == layer }.forEach {
                appendLine("D${ap.code("C," + mm(it.width))}*")
                appendLine("${xy(it.segment.a)}D02*")
                appendLine("${xy(it.segment.b)}D01*")
            }
            val flashes = board.pads.filter { it.isOn(layer) && !it.npth }.map { (padSpec(it.shape, it.diameter)) to it.center } +
                board.vias.filter { it.isOn(layer) }.map { ("C," + mm(it.diameter)) to it.center }
            flashes.forEach { (spec, c) ->
                appendLine("D${ap.code(spec)}*")
                appendLine("${xy(c)}D03*")
            }
        }
        val side = when (layer) { 0 -> "Top"; board.copperLayers - 1 -> "Bot"; else -> "Inr" }
        return document("Copper,L${layer + 1},$side", ap, body)
    }

    /** Region fill of the board minus the edge clearance, then clear-polarity gaps around foreign copper. */
    private fun pour(board: Board, pour: Pour, ap: Apertures): String = buildString {
        // The region is the whole outline; a clear-polarity stroke twice the edge clearance wide along every edge
        // removes the edge margin again, which works for any polygon.
        val poly = board.polygon
        appendLine("G36*")
        appendLine("${xy(poly[0])}D02*")
        (poly.drop(1) + poly[0]).forEach { appendLine("${xy(it)}D01*") }
        appendLine("G37*")
        val gap = board.clearanceOf(pour)
        appendLine("%LPC*%")
        appendLine("D${ap.code("C," + mm(2 * board.rules.edgeClearance))}*")
        appendLine("${xy(poly[0])}D02*")
        (poly.drop(1) + poly[0]).forEach { appendLine("${xy(it)}D01*") }
        for (p in board.pads.filter { pour.clears(it.net) && it.isOn(pour.layer) }) {
            appendLine("D${ap.code(padSpec(p.shape, p.diameter + 2 * gap))}*")
            appendLine("${xy(p.center)}D03*")
        }
        for (v in board.vias.filter { pour.clears(it.net) && it.isOn(pour.layer) }) {
            appendLine("D${ap.code("C," + mm(v.diameter + 2 * gap))}*")
            appendLine("${xy(v.center)}D03*")
        }
        for (t in board.traces.filter { pour.clears(it.net) && it.layer == pour.layer }) {
            appendLine("D${ap.code("C," + mm(t.width + 2 * gap))}*")
            appendLine("${xy(t.segment.a)}D02*")
            appendLine("${xy(t.segment.b)}D01*")
        }
        for (b in PourGeometry.islands(board, pour)) {
            appendLine("G36*")
            appendLine("${xy(b.corners[0])}D02*")
            (b.corners.drop(1) + b.corners[0]).forEach { appendLine("${xy(it)}D01*") }
            appendLine("G37*")
        }
        val thermals = PourGeometry.thermals(board, pour)
        for (th in thermals) {
            appendLine("D${ap.code("C," + mm(2 * th.clearRadius))}*")
            appendLine("${xy(th.center)}D03*")
        }
        appendLine("%LPD*%")
        for (th in thermals) for (s in th.spokes) {
            appendLine("D${ap.code("C," + mm(th.spokeWidth))}*")
            appendLine("${xy(s.a)}D02*")
            appendLine("${xy(s.b)}D01*")
        }
    }

    /** SMD pad openings for the stencil, on one side. Through-hole pads get no paste. */
    private fun paste(board: Board, layer: Int): String {
        val ap = Apertures()
        val body = buildString {
            board.pads.filter { !it.isThroughHole && it.layer == layer }.forEach {
                appendLine("D${ap.code(padSpec(it.shape, it.diameter * 0.9))}*")
                appendLine("${xy(it.center)}D03*")
            }
        }
        return document("Paste,${if (layer == 0) "Top" else "Bot"}", ap, body)
    }

    /** Part outlines (gaps where pads are), pin 1 dots, reference designators and the title, for one side. */
    private fun silk(board: Board, parts: List<Placement>, bottom: Boolean, title: String): String {
        val ap = Apertures()
        val line = 0.15
        val body = buildString {
            val sideParts = parts.filter { it.bottom == bottom }
            val lineCode = ap.code("C," + mm(line))
            fun mx(x: Double, around: Double) = if (bottom) 2 * around - x else x
            for (part in sideParts) {
                val fp = part.component.footprint
                val hw = fp.bodyWidth / 2 + 0.3; val hd = fp.bodyDepth / 2 + 0.3
                val corners = listOf(Point(-hw, -hd), Point(hw, -hd), Point(hw, hd), Point(-hw, hd), Point(-hw, -hd))
                val pads = board.pads.filter { it.id.startsWith(part.ref + ".") }
                appendLine("D$lineCode*")
                for ((a, b) in corners.zipWithNext()) {
                    val pa = part.at + a.rotate(part.rotation); val pb = part.at + b.rotate(part.rotation)
                    val n = maxOf(1, (pa.distanceTo(pb) / 0.5).toInt())
                    for (i in 0 until n) {
                        val s0 = Point(pa.x + (pb.x - pa.x) * i / n, pa.y + (pb.y - pa.y) * i / n)
                        val s1 = Point(pa.x + (pb.x - pa.x) * (i + 1) / n, pa.y + (pb.y - pa.y) * (i + 1) / n)
                        val mid = Point((s0.x + s1.x) / 2, (s0.y + s1.y) / 2)
                        if (pads.any { it.center.distanceTo(mid) < it.radius + line / 2 + 0.2 }) continue
                        appendLine("${xy(Point(mx(s0.x, part.at.x), s0.y))}D02*")
                        appendLine("${xy(Point(mx(s1.x, part.at.x), s1.y))}D01*")
                    }
                }
                val first = fp.pads.firstOrNull()
                if (first != null && fp.pads.size > 2) {
                    val dot = part.at + (first.offset + Point(-(first.diameter / 2 + 0.7), 0.0)).rotate(part.rotation)
                    appendLine("D${ap.code("C,0.400000")}*")
                    appendLine("${xy(Point(mx(dot.x, part.at.x), dot.y))}D03*")
                }
                val padTop = pads.minOfOrNull { it.center.y - it.radius } ?: part.at.y
                val top = minOf(part.at.y - maxOf(hw, hd), padTop)
                append(text(ap, part.ref, part.at.x, top - 1.1, 1.4, bottom))
            }
            if (title.isNotBlank()) append(text(ap, title.take(30), board.width / 2, board.height - 1.8, 1.6, bottom))
        }
        return document("Legend,${if (bottom) "Bot" else "Top"}", ap, body)
    }

    /** 5x7 pixel text centred at ([cx], [cy]); each pixel row run is one stroke. Bottom text is mirrored. */
    private fun text(ap: Apertures, s: String, cx: Double, cy: Double, height: Double, mirror: Boolean): String = buildString {
        val chars = s.uppercase().filter { it == ' ' || com.pcbstudio.engine.render3d.ComponentModels.FONT.containsKey(it) }
        if (chars.isEmpty() || s.startsWith("#")) return@buildString
        val px = height / 7
        appendLine("D${ap.code("C," + mm(px))}*")
        val total = chars.length * 6 * px - px
        var x0 = cx - total / 2
        for (ch in chars) {
            val g = com.pcbstudio.engine.render3d.ComponentModels.FONT[ch]
            if (g != null && g.length == 35) for (row in 0 until 7) {
                var col = 0
                while (col < 5) {
                    if (g[row * 5 + col] == '#') {
                        var end = col
                        while (end + 1 < 5 && g[row * 5 + end + 1] == '#') end++
                        val y = cy - 3.5 * px + (row + 0.5) * px
                        fun fx(x: Double) = if (mirror) 2 * cx - x else x
                        appendLine("${xy(Point(fx(x0 + (col + 0.5) * px), y))}D02*")
                        appendLine("${xy(Point(fx(x0 + (end + 0.5) * px), y))}D01*")
                        col = end + 1
                    } else col++
                }
            }
            x0 += 6 * px
        }
    }

    private fun stackup(board: Board): String = buildString {
        appendLine("Stack-up (written by AndroidPCBStudio)")
        appendLine("Copper layers: ${if (board.singleSided) 1 else board.copperLayers}")
        appendLine("Finished thickness: ${board.stackup.thickness} mm")
        appendLine("Copper weight: ${board.stackup.copperOz} oz (${"%.3f".format(Locale.US, board.stackup.copperMm)} mm)")
        board.netRules.forEach { (n, r) -> appendLine("Net rule $n: width=${r.width ?: "default"} clearance=${r.clearance ?: "default"}") }
        board.pours.forEach { appendLine("Pour: layer ${it.layer + 1} net ${it.net}") }
    }

    private fun mask(board: Board, layer: Int, expansion: Double = 0.05): String {
        val ap = Apertures()
        // SMD pads are only opened on their own side. Vias stay tented.
        val body = buildString {
            board.pads.filter { it.isOn(layer) && !it.npth }.forEach {
                appendLine("D${ap.code(padSpec(it.shape, it.diameter + 2 * expansion))}*")
                appendLine("${xy(it.center)}D03*")
            }
        }
        return document("Soldermask,${if (layer == 0) "Top" else "Bot"}", ap, body)
    }

    private fun outline(board: Board): String {
        val ap = Apertures()
        val code = ap.code("C," + mm(0.1))
        val corners = board.polygon + board.polygon[0]
        val body = buildString {
            appendLine("D$code*")
            appendLine("${xy(corners[0])}D02*")
            corners.drop(1).forEach { appendLine("${xy(it)}D01*") }
        }
        return document("Profile,NP", ap, body)
    }

    private fun drill(holes: List<Pair<Double, Point>>): String = buildString {
        val tools = holes.groupBy({ mm(it.first) }, { it.second }).toSortedMap(compareBy { it.toDouble() })
        appendLine("M48")
        appendLine("METRIC,TZ")
        tools.keys.forEachIndexed { i, d -> appendLine("T${i + 1}C$d") }
        appendLine("%")
        appendLine("G90")
        tools.values.forEachIndexed { i, points ->
            appendLine("T${i + 1}")
            points.forEach { appendLine(String.format(Locale.US, "X%.3fY%.3f", it.x, it.y)) }
        }
        appendLine("M30")
    }
}

/** A part placed on the board, for assembly outputs. */
data class Placement(val ref: String, val component: Component, val at: Point, val rotation: Int = 0, val bottom: Boolean = false)

/** BOM and pick-and-place CSV writers. */
object AssemblyExporter {
    private fun cell(s: String): String {
        // Neutralise spreadsheet formula injection, then quote per RFC 4180.
        val safe = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
        return if (safe.any { it in ",\"\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    /** Grouped bill of materials. */
    fun bom(parts: List<Placement>): String = buildString {
        appendLine("Quantity,References,Value,Footprint,Datasheet")
        parts.groupBy { it.component.id }.values.forEach { g ->
            val c = g[0].component
            val row = listOf(g.size.toString(), g.joinToString(" ") { it.ref }, c.name, c.footprint.name, c.datasheetUrl)
            appendLine(row.joinToString(",") { cell(it) })
        }
    }

    /** Centroid file; coordinates in millimetres. */
    fun pickAndPlace(parts: List<Placement>): String = buildString {
        appendLine("Ref,Value,Footprint,X_mm,Y_mm,Rotation,Side")
        parts.forEach {
            val row = listOf(cell(it.ref), cell(it.component.name), cell(it.component.footprint.name),
                String.format(Locale.US, "%.3f", it.at.x), String.format(Locale.US, "%.3f", it.at.y),
                (Math.floorMod(it.rotation, 4) * 90).toString(), if (it.bottom) "bottom" else "top")
            appendLine(row.joinToString(","))
        }
    }
}
