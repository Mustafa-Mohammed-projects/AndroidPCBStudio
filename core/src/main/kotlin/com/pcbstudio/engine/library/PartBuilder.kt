package com.pcbstudio.engine.library

import com.pcbstudio.domain.model.*
import java.util.Locale

/** How the pads of a hand-made footprint are generated. */
sealed class PadPattern {
    /** Reuse a library footprint by name (for example "0805" or "SOIC-8"). */
    data class Preset(val name: String) : PadPattern()
    /** Two rows, numbered counter-clockwise from the bottom left like DIP and SOIC. [drill] 0 makes SMD pads. */
    data class Dual(val pins: Int, val pitch: Double, val rowSpacing: Double, val padSize: Double, val drill: Double = 0.0) : PadPattern()
    /** One row, pin 1 on the left. */
    data class Single(val pins: Int, val pitch: Double, val padSize: Double, val drill: Double = 0.0) : PadPattern()
    /** Rows by columns grid numbered A1.. like a BGA ("A1", "A2", ...). */
    data class Grid(val rows: Int, val cols: Int, val pitch: Double, val padSize: Double) : PadPattern()
    /** Hand-placed pads. */
    data class Custom(val pads: List<FootprintPad>) : PadPattern()
}

/** A symbol pin as typed in the editor: [side] is left, right, top, bottom or null for automatic. */
data class PartPin(val number: String, val name: String = "", val side: String? = null)

/** Everything the part editor collects. */
data class PartSpec(
    val name: String,
    val refPrefix: String = "U",
    val category: String = "IC",
    val value: String = name,
    val pins: List<PartPin>,
    val pattern: PadPattern,
    val bodyW: Double = 5.0, val bodyD: Double = 5.0, val bodyH: Double = 2.0,
    val colorHex: String = "2B2B2B",
    val datasheet: String = "",
    val spice: String? = null,
)

/**
 * Makes user parts without writing JSON by hand: the editor fills a [PartSpec], [json] turns it into the
 * `.pcbcomp` text (so it can be saved and shared) and [build] validates it through [CustomComponents].
 */
object PartBuilder {
    private fun fmt(v: Double) = String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')

    /** Generates the pads of [pattern]. */
    fun pads(pattern: PadPattern): List<FootprintPad> = when (pattern) {
        is PadPattern.Preset -> ComponentLibrary.components().firstOrNull { it.footprint.name.equals(pattern.name, true) && it.customCategory == null }
            ?.footprint?.pads ?: throw IllegalArgumentException("Unknown footprint \"${pattern.name}\"")
        is PadPattern.Dual -> {
            require(pattern.pins >= 2 && pattern.pins % 2 == 0 && pattern.pins <= 128) { "Two-row footprints need an even pin count (2..128)" }
            val half = pattern.pins / 2
            val shape = if (pattern.drill > 0) PadShape.ROUND else PadShape.RECT
            (0 until pattern.pins).map { i ->
                val left = i < half
                val k = if (left) i else pattern.pins - 1 - i
                val x = if (left) -pattern.rowSpacing / 2 else pattern.rowSpacing / 2
                val y = (half - 1) / 2.0 * pattern.pitch - k * pattern.pitch
                FootprintPad((i + 1).toString(), Point(x, -y), pattern.padSize, pattern.drill,
                    if (pattern.drill > 0 && i != 0) PadShape.ROUND else if (pattern.drill > 0) PadShape.RECT else shape)
            }
        }
        is PadPattern.Single -> {
            require(pattern.pins in 1..128) { "Pin count must be 1..128" }
            (0 until pattern.pins).map { i ->
                FootprintPad((i + 1).toString(), Point((i - (pattern.pins - 1) / 2.0) * pattern.pitch, 0.0), pattern.padSize, pattern.drill,
                    if (pattern.drill > 0 && i != 0) PadShape.ROUND else PadShape.RECT)
            }
        }
        is PadPattern.Grid -> {
            require(pattern.rows in 1..26 && pattern.cols in 1..26) { "Grid must be at most 26 x 26" }
            val letters = "ABCDEFGHJKLMNPRTUVWY"
            require(pattern.rows <= letters.length) { "Grid has too many rows" }
            (0 until pattern.rows).flatMap { r ->
                (0 until pattern.cols).map { c ->
                    FootprintPad("${letters[r]}${c + 1}", Point((c - (pattern.cols - 1) / 2.0) * pattern.pitch, (r - (pattern.rows - 1) / 2.0) * pattern.pitch),
                        pattern.padSize, 0.0, PadShape.ROUND)
                }
            }
        }
        is PadPattern.Custom -> pattern.pads
    }

    private fun esc(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\""

    /** The `.pcbcomp` text for [spec]. */
    fun json(spec: PartSpec): String {
        val pads = pads(spec.pattern)
        val b = StringBuilder("{\n")
        b.append("  \"format\": \"${CustomComponents.FORMAT}\",\n")
        b.append("  \"name\": ${esc(spec.name)},\n  \"value\": ${esc(spec.value)},\n  \"refPrefix\": ${esc(spec.refPrefix)},\n  \"category\": ${esc(spec.category)},\n")
        if (spec.datasheet.isNotBlank()) b.append("  \"datasheet\": ${esc(spec.datasheet)},\n")
        if (!spec.spice.isNullOrBlank()) b.append("  \"spice\": ${esc(spec.spice)},\n")
        b.append("  \"symbol\": { \"kind\": \"box\", \"pins\": [")
        b.append(spec.pins.joinToString(",") { p ->
            "{ \"number\": ${esc(p.number)}, \"name\": ${esc(p.name)}" + (p.side?.let { ", \"side\": ${esc(it)}" } ?: "") + " }"
        })
        b.append("] },\n")
        b.append("  \"footprint\": { \"name\": ${esc((spec.pattern as? PadPattern.Preset)?.name ?: spec.name)}, \"pads\": [")
        b.append(pads.joinToString(",") { p ->
            "{ \"number\": ${esc(p.number)}, \"x\": ${fmt(p.offset.x)}, \"y\": ${fmt(p.offset.y)}, \"size\": ${fmt(p.diameter)}, \"drill\": ${fmt(p.drill)}, " +
                "\"shape\": \"${if (p.shape == PadShape.RECT) "rect" else "round"}\" }"
        })
        b.append("], \"body\": { \"w\": ${fmt(spec.bodyW)}, \"d\": ${fmt(spec.bodyD)}, \"h\": ${fmt(spec.bodyH)} } },\n")
        b.append("  \"model3d\": { \"shape\": \"box\", \"color\": \"#${spec.colorHex.removePrefix("#")}\" }\n}\n")
        return b.toString()
    }

    /** Validated component for [spec] (not registered). */
    fun build(spec: PartSpec): Component = CustomComponents.parse(json(spec)).single()

    /** Default pins numbered 1..n for a footprint, used as the starting point in the editor. */
    fun defaultPins(pattern: PadPattern): List<PartPin> = pads(pattern).map { PartPin(it.number) }

    /** `.pcbcomp` text for a part imported from KiCad, keeping the side of every pin. */
    fun json(def: KiCadImport.SymbolDef, footprint: Footprint?): String {
        val pattern = if (footprint != null) PadPattern.Custom(footprint.pads) else PadPattern.Custom(emptyList())
        val spec = PartSpec(def.name, def.reference.filter { it.isLetter() }.take(4).ifEmpty { "U" }, "KiCad", def.value,
            def.pins.map { PartPin(it.number, it.name, it.side) }, pattern,
            footprint?.bodyWidth ?: 5.0, footprint?.bodyDepth ?: 5.0, footprint?.bodyHeight ?: 2.0, datasheet = def.datasheet)
        return json(spec)
    }
}
