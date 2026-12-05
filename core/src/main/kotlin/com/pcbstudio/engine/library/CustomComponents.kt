package com.pcbstudio.engine.library

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.render3d.Mesh
import com.pcbstudio.engine.render3d.ModelImport
import com.pcbstudio.engine.render3d.StepImport
import com.pcbstudio.utils.Json
import com.pcbstudio.utils.decodeBase64

/**
 * Reads user-made component files (`.pcbcomp` / `.json`, see docs/COMPONENT_FORMAT.md): symbol, footprint, 3D model,
 * category and SPICE text in one file. Every error is reported as [IllegalArgumentException] with a readable message.
 */
object CustomComponents {
    const val FORMAT = "pcbstudio-component"
    private const val MAX_PINS = 400

    @Suppress("UNCHECKED_CAST")
    private fun map(v: Any?, what: String): Map<String, Any?> = v as? Map<String, Any?> ?: throw IllegalArgumentException("$what must be an object")
    private fun list(v: Any?, what: String): List<Any?> = v as? List<Any?> ?: throw IllegalArgumentException("$what must be a list")
    private fun str(m: Map<String, Any?>, k: String, what: String, required: Boolean = false): String? {
        val v = m[k]
        if (v == null) { require(!required) { "$what: \"$k\" is required" }; return null }
        return (v as? String) ?: throw IllegalArgumentException("$what: \"$k\" must be text")
    }
    private fun dbl(m: Map<String, Any?>, k: String, what: String, default: Double? = null): Double {
        val v = m[k] ?: return default ?: throw IllegalArgumentException("$what: \"$k\" is required")
        return (v as? Double)?.takeIf { it.isFinite() } ?: throw IllegalArgumentException("$what: \"$k\" must be a number")
    }

    private fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9.]+"), "-").trim('-').ifEmpty { "part" }

    private fun color(text: String?, default: Int): Int {
        if (text == null) return default
        val t = text.trim().removePrefix("#")
        require(t.length == 6 && t.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "Bad colour \"$text\" (use #RRGGBB)" }
        return t.toInt(16)
    }

    private fun footprint(v: Any?, name: String): Footprint {
        if (v == null) return Footprint("-", emptyList(), 0.0, 0.0, 0.0)
        if (v is String) {
            return ComponentLibrary.components().firstOrNull { it.footprint.name.equals(v, true) && it.customCategory == null }?.footprint
                ?: throw IllegalArgumentException("$name: unknown footprint preset \"$v\"")
        }
        val m = map(v, "$name footprint")
        val pads = list(m["pads"] ?: emptyList<Any?>(), "$name pads")
        require(pads.size <= MAX_PINS) { "$name: too many pads" }
        val seen = HashSet<String>()
        val out = pads.mapIndexed { i, raw ->
            val p = map(raw, "$name pad #${i + 1}")
            val number = str(p, "number", "$name pad #${i + 1}", true)!!.trim()
            require(number.isNotEmpty() && number.none { it.isWhitespace() }) { "$name: bad pad number \"$number\"" }
            require(seen.add(number)) { "$name: duplicate pad number $number" }
            val size = dbl(p, "size", "$name pad $number")
            val drill = dbl(p, "drill", "$name pad $number", 0.0)
            require(size in 0.1..20.0) { "$name pad $number: size out of range" }
            require(drill in 0.0..size) { "$name pad $number: drill must be between 0 and the pad size" }
            val shape = when (str(p, "shape", "$name pad $number")?.lowercase()) {
                null -> if (drill == 0.0) PadShape.RECT else PadShape.ROUND
                "rect", "square" -> PadShape.RECT
                "round", "circle" -> PadShape.ROUND
                else -> throw IllegalArgumentException("$name pad $number: shape must be rect or round")
            }
            val x = dbl(p, "x", "$name pad $number"); val y = dbl(p, "y", "$name pad $number")
            require(kotlin.math.abs(x) < 500 && kotlin.math.abs(y) < 500) { "$name pad $number: position out of range" }
            FootprintPad(number, Point(x, y), size, drill, shape)
        }
        val body = (m["body"] as? Map<*, *>)?.let { map(it, "$name body") } ?: emptyMap()
        val fpName = str(m, "name", "$name footprint") ?: "$name-fp"
        return Footprint(fpName, out, dbl(body, "w", "$name body", 5.0), dbl(body, "d", "$name body", 5.0), dbl(body, "h", "$name body", 2.0))
    }

    private fun model(v: Any?, name: String, fallback: Int): Model3D {
        if (v == null) return Model3D(BodyShape.BOX, fallback)
        val m = map(v, "$name model3d")
        val rgb = color(str(m, "color", "$name model3d"), fallback)
        val shape = when (str(m, "shape", "$name model3d")?.lowercase()) {
            null, "box" -> BodyShape.BOX
            "cylinder" -> BodyShape.CYLINDER
            else -> throw IllegalArgumentException("$name model3d: shape must be box or cylinder")
        }
        val unit = when (val u = str(m, "unit", "$name model3d")?.lowercase()) {
            null -> null; "mm" -> 1.0; "cm" -> 10.0; "m" -> 1000.0; "in" -> 25.4
            else -> throw IllegalArgumentException("$name model3d: unknown unit \"$u\"")
        }
        val scale = dbl(m, "scale", "$name model3d", 1.0)
        require(scale in 0.001..1000.0) { "$name model3d: scale out of range" }
        val meshes: List<Mesh>? = when {
            m["glbBase64"] != null -> ModelImport.glb(decodeBase64(str(m, "glbBase64", name, true)!!), (unit ?: 1000.0) * scale)
            m["stlBase64"] != null -> ModelImport.stl(decodeBase64(str(m, "stlBase64", name, true)!!), rgb, (unit ?: 1.0) * scale,
                str(m, "upAxis", name)?.lowercase() != "y")
            m["step"] != null || m["stepBase64"] != null -> {
                val text = if (m["step"] != null) str(m, "step", name, true)!! else String(decodeBase64(str(m, "stepBase64", name, true)!!), Charsets.UTF_8)
                StepImport.parse(text, rgb).meshes
            }
            m["obj"] != null -> ModelImport.obj(str(m, "obj", name, true)!!, rgb, (unit ?: 1.0) * scale, str(m, "upAxis", name)?.lowercase() == "z")
            else -> null
        }
        val placed = meshes?.let { if (m["autoCenter"] == false) it else ModelImport.centered(it) }
        return Model3D(shape, rgb, placed)
    }

    private fun parseOne(m: Map<String, Any?>, index: Int): Component {
        val name = str(m, "name", "component #${index + 1}", true)!!.trim()
        require(name.isNotEmpty() && name.length <= 60) { "component #${index + 1}: name must be 1..60 characters" }
        val fp = footprint(m["footprint"], name)

        val categoryText = str(m, "category", name)?.trim().orEmpty()
        val builtIn = Category.entries.firstOrNull { it.name.equals(categoryText, true) }
        require(categoryText.length <= 30) { "$name: category name too long" }
        val category = builtIn ?: Category.MISC
        val custom = if (categoryText.isEmpty() || builtIn != null) null else categoryText

        val prefix = (str(m, "refPrefix", name) ?: ComponentLibrary.prefixes[category] ?: "U").trim()
        require(prefix.matches(Regex("[A-Za-z]{1,4}"))) { "$name: refPrefix must be 1-4 letters" }

        // Symbol.
        val sym = (m["symbol"] as? Map<*, *>)?.let { map(it, "$name symbol") } ?: emptyMap()
        val kindText = str(sym, "kind", name)?.uppercase() ?: "BOX"
        val kind = SymbolKind.entries.firstOrNull { it.name == kindText || it.name.equals(kindText.replace("-", "_"), true) }
            ?: throw IllegalArgumentException("$name symbol: unknown kind \"$kindText\" (${SymbolKind.entries.joinToString { it.name.lowercase() }})")
        val pinDefs = (sym["pins"] as? List<*>)?.mapIndexed { i, raw ->
            val p = map(raw, "$name pin #${i + 1}")
            Triple(str(p, "number", "$name pin #${i + 1}", true)!!.trim(), str(p, "name", name).orEmpty(), str(p, "side", name)?.lowercase())
        }
        val specs = pinDefs?.map { PinSpec(it.first, it.second) } ?: fp.pads.map { PinSpec(it.number, "") }
        require(specs.isNotEmpty()) { "$name: a component needs at least one pin or pad" }
        require(specs.size <= MAX_PINS) { "$name: too many pins" }
        require(specs.map { it.number }.toSet().size == specs.size) { "$name: duplicate pin numbers" }
        if (fp.pads.isNotEmpty()) {
            require(specs.map { it.number }.toSet() == fp.pads.map { it.number }.toSet()) {
                "$name: symbol pin numbers must match footprint pad numbers (${fp.pads.joinToString { it.number }})"
            }
        }
        val layout = pinDefs?.takeIf { d -> d.any { it.third != null } }?.let { d ->
            fun side(s: String) = d.filter { it.third == s }.map { it.first }
            Layout(side("left"), side("right"), side("top"), side("bottom"))
        }
        val symbol = try {
            SymbolArt.build(kind, specs, layout)
        } catch (e: RuntimeException) {
            throw IllegalArgumentException("$name: symbol kind ${kind.name.lowercase()} does not fit ${specs.size} pins (${e.message})", e)
        }

        val baseId = str(m, "id", name)?.takeIf { it.isNotBlank() } ?: name
        val id = "user-" + slug(baseId.removePrefix("user-"))
        val url = str(m, "datasheet", name)?.trim().orEmpty()
        require(url.isEmpty() || url.startsWith("https://") || url.startsWith("http://")) { "$name: datasheet must be an http(s) link" }
        return Component(
            id, name, str(m, "value", name) ?: name, prefix, category, symbol, fp,
            model(m["model3d"], name, 0x2B2B2B), url, str(m, "spice", name), pinDefs?.any { it.second.isNotEmpty() } == true,
            null, custom,
        )
    }

    /**
     * Parses a component file. A file may hold one component (`"components"` omitted, fields at top level) or
     * several in a `"components"` list.
     */
    fun parse(text: String): List<Component> {
        require(text.length <= 40_000_000) { "File is too large" }
        val root = map(Json.parse(text), "File")
        val declared = root["format"]
        require(declared == null || declared == FORMAT) { "Not a $FORMAT file" }
        val items = if (root["components"] != null) list(root["components"], "components").map { map(it, "component") } else listOf(root)
        require(items.isNotEmpty()) { "No components in file" }
        val parsed = items.mapIndexed { i, m -> parseOne(m, i) }
        require(parsed.map { it.id }.toSet().size == parsed.size) { "Two components in the file share the same id" }
        return parsed
    }

    /** Parses and registers the parts in [ComponentLibrary]. Returns them. */
    fun import(text: String): List<Component> = parse(text).also { ComponentLibrary.register(it) }
}
