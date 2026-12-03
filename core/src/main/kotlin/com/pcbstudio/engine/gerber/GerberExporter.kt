package com.pcbstudio.engine.gerber

import com.pcbstudio.domain.model.*
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Exports RS-274X (format 4.6, millimetres) and Excellon drill files.
 * Not yet emitted: silkscreen, paste layers and copper pours.
 * Always inspect the output in a Gerber viewer before ordering boards.
 */
class GerberExporter {
    /** Returns file name to content for the whole fabrication set. */
    fun export(board: Board, name: String = "board"): Map<String, String> {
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
        files["$name-Edge_Cuts.gm1"] = outline(board)
        val through = board.vias.filter { it.type(board.copperLayers) == ViaType.THROUGH }
        files["$name-PTH.drl"] = drill(
            board.pads.filter { it.isThroughHole }.map { it.drill to it.center } + through.map { it.drill to it.center },
        )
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
            board.traces.filter { it.layer == layer }.forEach {
                appendLine("D${ap.code("C," + mm(it.width))}*")
                appendLine("${xy(it.segment.a)}D02*")
                appendLine("${xy(it.segment.b)}D01*")
            }
            val flashes = board.pads.filter { it.isOn(layer) }.map { (padSpec(it.shape, it.diameter)) to it.center } +
                board.vias.filter { it.isOn(layer) }.map { ("C," + mm(it.diameter)) to it.center }
            flashes.forEach { (spec, c) ->
                appendLine("D${ap.code(spec)}*")
                appendLine("${xy(c)}D03*")
            }
        }
        val side = when (layer) { 0 -> "Top"; board.copperLayers - 1 -> "Bot"; else -> "Inr" }
        return document("Copper,L${layer + 1},$side", ap, body)
    }

    private fun mask(board: Board, layer: Int, expansion: Double = 0.05): String {
        val ap = Apertures()
        // SMD pads are only opened on their own side. Vias stay tented.
        val body = buildString {
            board.pads.filter { it.isOn(layer) }.forEach {
                appendLine("D${ap.code(padSpec(it.shape, it.diameter + 2 * expansion))}*")
                appendLine("${xy(it.center)}D03*")
            }
        }
        return document("Soldermask,${if (layer == 0) "Top" else "Bot"}", ap, body)
    }

    private fun outline(board: Board): String {
        val ap = Apertures()
        val code = ap.code("C," + mm(0.1))
        val corners = listOf(
            Point(0.0, 0.0), Point(board.width, 0.0), Point(board.width, board.height),
            Point(0.0, board.height), Point(0.0, 0.0),
        )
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
