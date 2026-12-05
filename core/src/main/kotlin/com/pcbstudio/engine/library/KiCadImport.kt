package com.pcbstudio.engine.library

import com.pcbstudio.domain.model.*

/**
 * Reads KiCad library files: `.kicad_mod` footprints and `.kicad_sym` symbol libraries (KiCad 6 and later, the
 * S-expression formats). Only what this app uses is read: pads, pins and sizes. Graphics, fields and 3D links are
 * ignored. Errors are reported as [IllegalArgumentException].
 */
object KiCadImport {
    /** A parsed S-expression: an atom (text) or a list. */
    sealed class Node {
        data class Atom(val text: String) : Node()
        data class Group(val items: List<Node>) : Node()
    }

    private val Node.head: String? get() = ((this as? Node.Group)?.items?.firstOrNull() as? Node.Atom)?.text
    private val Node.atom: String? get() = (this as? Node.Atom)?.text
    private fun Node.children(name: String): List<Node.Group> = (this as? Node.Group)?.items?.drop(1).orEmpty()
        .filterIsInstance<Node.Group>().filter { it.head == name }
    private fun Node.child(name: String): Node.Group? = children(name).firstOrNull()
    private fun Node.arg(i: Int): String? = (this as? Node.Group)?.items?.getOrNull(i)?.atom
    private fun Node.num(i: Int): Double? = arg(i)?.toDoubleOrNull()?.takeIf { it.isFinite() }

    fun parse(text: String): Node {
        require(text.length <= 20_000_000) { "File is too large" }
        var i = 0
        fun skipSpace() {
            while (i < text.length && (text[i].isWhitespace())) i++
        }
        fun atom(): Node {
            if (text[i] == '"') {
                i++
                val sb = StringBuilder()
                while (i < text.length && text[i] != '"') {
                    if (text[i] == '\\' && i + 1 < text.length) i++
                    sb.append(text[i]); i++
                }
                require(i < text.length) { "KiCad file: unterminated string" }
                i++
                return Node.Atom(sb.toString())
            }
            val start = i
            while (i < text.length && !text[i].isWhitespace() && text[i] != '(' && text[i] != ')') i++
            return Node.Atom(text.substring(start, i))
        }
        fun group(depth: Int): Node {
            require(depth < 64) { "KiCad file: nested too deeply" }
            i++ // (
            val items = ArrayList<Node>()
            while (true) {
                skipSpace()
                require(i < text.length) { "KiCad file: missing )" }
                when (text[i]) {
                    ')' -> { i++; return Node.Group(items) }
                    '(' -> items += group(depth + 1)
                    else -> items += atom()
                }
            }
        }
        skipSpace()
        require(i < text.length && text[i] == '(') { "Not a KiCad file" }
        return group(0)
    }

    /** Footprint from a `.kicad_mod` file. Non-plated mounting pads are skipped (add them as mounting holes). */
    fun footprint(text: String): Footprint {
        val root = parse(text)
        require(root.head == "footprint" || root.head == "module") { "Not a KiCad footprint" }
        val name = root.arg(1) ?: "footprint"
        val pads = ArrayList<FootprintPad>()
        val seen = HashSet<String>()
        for (p in root.children("pad")) {
            val type = p.arg(2); val shapeText = p.arg(3)
            if (type == "np_thru_hole") continue
            val at = p.child("at") ?: continue
            val size = p.child("size") ?: continue
            val number = (p.arg(1) ?: "")
            if (number.isBlank()) continue
            val sx = size.num(1) ?: continue; val sy = size.num(2) ?: sx
            val drill = p.child("drill")?.let { d -> if (d.arg(1) == "oval") d.num(2) else d.num(1) } ?: 0.0
            val diameter = maxOf(sx, sy)
            require(diameter in 0.05..40.0) { "Pad $number: size out of range" }
            require(drill in 0.0..diameter) { "Pad $number: drill larger than the pad" }
            val shape = if (shapeText == "circle" && drill > 0) PadShape.ROUND else if (shapeText == "circle") PadShape.ROUND else PadShape.RECT
            val key = number
            if (!seen.add(key)) continue // stacked pads with one number are the same pin
            pads += FootprintPad(number, Point(at.num(1) ?: 0.0, at.num(2) ?: 0.0), diameter, drill, shape)
        }
        require(pads.isNotEmpty()) { "Footprint has no usable pads" }
        // Body size: courtyard or fab rectangle when present, else the pad extent.
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
        for (kind in listOf("fp_rect", "fp_line")) for (g in root.children(kind)) {
            val layer = g.child("layer")?.arg(1) ?: continue
            if (layer != "F.CrtYd" && layer != "F.Fab") continue
            for (k in listOf("start", "end")) g.child(k)?.let { n -> n.num(1)?.let(xs::add); n.num(2)?.let(ys::add) }
        }
        val w = if (xs.size >= 2) xs.max() - xs.min() else pads.maxOf { it.offset.x + it.diameter / 2 } - pads.minOf { it.offset.x - it.diameter / 2 }
        val d = if (ys.size >= 2) ys.max() - ys.min() else pads.maxOf { it.offset.y + it.diameter / 2 } - pads.minOf { it.offset.y - it.diameter / 2 }
        val height = if (pads.any { it.drill > 0 }) 5.0 else 1.5
        return Footprint(name.substringAfter(':'), pads, w.coerceIn(0.5, 200.0), d.coerceIn(0.5, 200.0), height)
    }

    /** One symbol read from a `.kicad_sym` library. */
    data class SymbolDef(val name: String, val reference: String, val value: String, val datasheet: String, val pins: List<KiPin>)

    /** A pin with the side of the body it belongs on. */
    data class KiPin(val number: String, val name: String, val side: String)

    /** All symbols of a `.kicad_sym` file (derived symbols without their own pins are skipped). */
    fun symbols(text: String): List<SymbolDef> {
        val root = parse(text)
        require(root.head == "kicad_symbol_lib") { "Not a KiCad symbol library" }
        return root.children("symbol").mapNotNull { sym ->
            val name = sym.arg(1) ?: return@mapNotNull null
            fun prop(key: String) = sym.children("property").firstOrNull { it.arg(1) == key }?.arg(2).orEmpty()
            val pins = ArrayList<KiPin>()
            // Pins live in unit sub-symbols ("name_1_1"); unit 0 and unit 1 are the common ones.
            for (unit in sym.children("symbol")) {
                val unitIndex = unit.arg(1)?.split('_')?.getOrNull(1)?.toIntOrNull()
                if (unitIndex != null && unitIndex > 1) continue
                for (p in unit.children("pin")) {
                    val at = p.child("at") ?: continue
                    val rot = (at.num(3) ?: 0.0).toInt().let { ((it % 360) + 360) % 360 }
                    val side = when (rot) { 0 -> "left"; 180 -> "right"; 90 -> "bottom"; else -> "top" }
                    val number = p.child("number")?.arg(1) ?: continue
                    val pinName = p.child("name")?.arg(1).orEmpty().let { if (it == "~") "" else it }
                    pins += KiPin(number, pinName, side)
                }
            }
            if (pins.isEmpty()) null else SymbolDef(name, prop("Reference").ifBlank { "U" }, prop("Value").ifBlank { name }, prop("Datasheet").let { if (it.startsWith("http")) it else "" }, pins)
        }
    }

    /**
     * Builds a library part from a symbol and (optionally) a footprint. When both are given their pin and pad numbers
     * must match. Without a footprint the part is schematic-only.
     */
    fun component(def: SymbolDef, footprint: Footprint?): Component {
        val numbers = def.pins.map { it.number }
        require(numbers.toSet().size == numbers.size) { "${def.name}: duplicate pin numbers" }
        require(def.pins.size <= 400) { "${def.name}: too many pins" }
        if (footprint != null) {
            require(footprint.pads.map { it.number }.toSet() == numbers.toSet()) {
                "${def.name}: pin numbers (${numbers.joinToString()}) do not match footprint pads (${footprint.pads.joinToString { it.number }})"
            }
        }
        val specs = def.pins.map { PinSpec(it.number, it.name) }
        fun side(s: String) = def.pins.filter { it.side == s }.map { it.name.ifEmpty { it.number } }
        // Names can repeat (several GND pins); the layout works by name, so fall back to numbers when ambiguous.
        val ambiguous = def.pins.map { it.name.ifEmpty { it.number } }.let { it.toSet().size != it.size }
        fun sideKeys(s: String) = if (ambiguous) def.pins.filter { it.side == s }.map { it.number } else side(s)
        val layout = Layout(sideKeys("left"), sideKeys("right"), sideKeys("top"), sideKeys("bottom"))
        val symbol = SymbolArt.build(SymbolKind.BOX, specs, layout)
        val prefix = def.reference.filter { it.isLetter() }.take(4).ifEmpty { "U" }
        val id = "user-kicad-" + def.name.lowercase().replace(Regex("[^a-z0-9.]+"), "-").trim('-')
        val fp = footprint ?: Footprint("-", emptyList(), 0.0, 0.0, 0.0)
        return Component(id, def.name, def.value, prefix, Category.IC, symbol, fp, Model3D(BodyShape.BOX, 0x2B2B2B),
            def.datasheet, null, def.pins.any { it.name.isNotEmpty() }, null, "KiCad")
    }
}
