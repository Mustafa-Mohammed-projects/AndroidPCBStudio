package com.pcbstudio.engine.render3d

import com.pcbstudio.domain.model.Outlines
import com.pcbstudio.domain.model.Point
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A deliberately limited reader for STEP (ISO 10303-21) solids, enough for typical component bodies.
 *
 * Supported faces: planar faces (lines and circular arcs as edges, outer boundary only) and cylindrical faces
 * (tessellated over their parametric range). Everything else (cones, spheres, tori, B-spline surfaces) and holes
 * inside planar faces are skipped; [Result.skipped] counts the skipped faces so the caller can warn the user.
 * It is not a CAD kernel: for exact models export STL, OBJ or GLB from your CAD tool.
 */
object StepImport {
    data class Result(val meshes: List<Mesh>, val faces: Int, val skipped: Int)

    // ---- tokens -----------------------------------------------------------------------------------------------------

    private sealed class Arg {
        data class Ref(val id: Int) : Arg()
        data class Num(val v: Double) : Arg()
        data class Text(val s: String) : Arg()
        data class Items(val list: List<Arg>) : Arg()
    }

    private class Entity(val type: String, val args: List<Arg>)

    private fun parseArgs(s: String, start: Int, out: ArrayList<Arg>): Int {
        var i = start
        while (i < s.length) {
            val c = s[i]
            when {
                c == ')' -> return i + 1
                c == ',' || c.isWhitespace() -> i++
                c == '(' -> { val inner = ArrayList<Arg>(); i = parseArgs(s, i + 1, inner); out += Arg.Items(inner) }
                c == '\'' -> {
                    var j = i + 1
                    while (j < s.length && !(s[j] == '\'' && (j + 1 >= s.length || s[j + 1] != '\''))) j += if (s[j] == '\'') 2 else 1
                    out += Arg.Text(s.substring(i + 1, min(j, s.length))); i = j + 1
                }
                c == '#' -> { var j = i + 1; while (j < s.length && s[j].isDigit()) j++; out += Arg.Ref(s.substring(i + 1, j).toIntOrNull() ?: -1); i = j }
                c == '*' || c == '$' -> { out += Arg.Text(c.toString()); i++ }
                c == '.' && i + 1 < s.length && s[i + 1].isLetter() -> {
                    val j = s.indexOf('.', i + 1).takeIf { it > 0 } ?: s.length
                    out += Arg.Text(s.substring(i + 1, j)); i = j + 1
                }
                c.isDigit() || c == '-' || c == '+' || c == '.' -> {
                    var j = i + 1
                    while (j < s.length && (s[j].isDigit() || s[j] in ".eE+-")) j++
                    out += Arg.Num(s.substring(i, j).toDoubleOrNull() ?: 0.0); i = j
                }
                else -> { // a typed value such as LENGTH_MEASURE(1.) or a name: skip the word, keep its arguments
                    var j = i
                    while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '_')) j++
                    if (j == i) { i++ } else { out += Arg.Text(s.substring(i, j)); i = j }
                }
            }
        }
        return i
    }

    private fun entities(text: String): Map<Int, Entity> {
        val dataStart = text.indexOf("DATA;").takeIf { it >= 0 } ?: 0
        val out = HashMap<Int, Entity>()
        val sb = StringBuilder()
        var inString = false
        var i = dataStart
        // Strip comments, then split statements on ';' outside strings.
        val body = text.substring(i).replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        for (ch in body) {
            if (ch == '\'') inString = !inString
            if (ch == ';' && !inString) {
                val st = sb.toString().trim(); sb.setLength(0)
                if (st.startsWith("#")) {
                    val eq = st.indexOf('=')
                    val id = st.substring(1, eq).trim().toIntOrNull() ?: continue
                    val rest = st.substring(eq + 1).trim()
                    val paren = rest.indexOf('(')
                    if (paren <= 0) continue // complex (multi-part) entities are not needed here
                    val args = ArrayList<Arg>()
                    parseArgs(rest, paren + 1, args)
                    out[id] = Entity(rest.substring(0, paren).trim().uppercase(), args)
                }
            } else sb.append(ch)
        }
        return out
    }

    // ---- geometry ---------------------------------------------------------------------------------------------------

    private class V(val x: Double, val y: Double, val z: Double) {
        operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
        operator fun times(k: Double) = V(x * k, y * k, z * k)
        fun dot(o: V) = x * o.x + y * o.y + z * o.z
        fun cross(o: V) = V(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
        fun unit(): V { val l = sqrt(dot(this)); return if (l < 1e-12) V(0.0, 0.0, 1.0) else V(x / l, y / l, z / l) }
    }

    private class Frame(val o: V, val x: V, val y: V, val z: V)

    fun parse(text: String, rgb: Int, maxTriangles: Int = ModelImport.MAX_TRIANGLES): Result {
        require(text.length <= 60_000_000) { "STEP file is too large" }
        require(text.contains("ISO-10303-21")) { "Not a STEP file" }
        val ents = entities(text)
        require(ents.isNotEmpty()) { "STEP file has no data section" }
        val unit = when {
            text.contains("INCH", ignoreCase = true) && text.contains("CONVERSION_BASED_UNIT") -> 25.4
            text.contains(".MILLI.", ignoreCase = true) && text.contains(".METRE.") -> 1.0
            text.contains(".CENTI.") && text.contains(".METRE.") -> 10.0
            text.contains(".METRE.") -> 1000.0
            else -> 1.0
        }
        fun ref(a: Arg?): Entity? = (a as? Arg.Ref)?.let { ents[it.id] }
        fun nums(a: Arg?): List<Double> = (a as? Arg.Items)?.list.orEmpty().filterIsInstance<Arg.Num>().map { it.v }
        fun point(a: Arg?): V? = ref(a)?.takeIf { it.type == "CARTESIAN_POINT" }?.let { e -> nums(e.args.getOrNull(1)).takeIf { it.size >= 3 }?.let { V(it[0] * unit, it[1] * unit, it[2] * unit) } }
        fun dir(a: Arg?): V? = ref(a)?.takeIf { it.type == "DIRECTION" }?.let { e -> nums(e.args.getOrNull(1)).takeIf { it.size >= 3 }?.let { V(it[0], it[1], it[2]).unit() } }
        fun frame(a: Arg?): Frame? {
            val e = ref(a)?.takeIf { it.type == "AXIS2_PLACEMENT_3D" } ?: return null
            val o = point(e.args.getOrNull(1)) ?: return null
            val z = dir(e.args.getOrNull(2)) ?: V(0.0, 0.0, 1.0)
            var x = dir(e.args.getOrNull(3)) ?: (if (abs(z.x) < 0.9) V(1.0, 0.0, 0.0) else V(0.0, 1.0, 0.0))
            x = (x - z * x.dot(z)).unit()
            return Frame(o, x, z.cross(x), z)
        }
        fun bool(a: Arg?, default: Boolean = true) = (a as? Arg.Text)?.s?.let { it == "T" } ?: default

        /** Points along one oriented edge from its start (inclusive) to its end (exclusive). */
        fun edgePoints(oe: Entity): List<V> {
            val edge = ref(oe.args.getOrNull(3))?.takeIf { it.type == "EDGE_CURVE" } ?: return emptyList()
            val v1 = point(ref(edge.args.getOrNull(1))?.args?.getOrNull(1)) ?: return emptyList()
            val v2 = point(ref(edge.args.getOrNull(2))?.args?.getOrNull(1)) ?: return emptyList()
            val sameSense = bool(edge.args.getOrNull(4)); val forward = bool(oe.args.getOrNull(4))
            val a = if (forward) v1 else v2; val b = if (forward) v2 else v1
            val curve = ref(edge.args.getOrNull(3))
            if (curve?.type == "CIRCLE") {
                val f = frame(curve.args.getOrNull(1)); val r = (curve.args.getOrNull(2) as? Arg.Num)?.v?.times(unit)
                if (f != null && r != null && r > 0) {
                    fun ang(p: V) = atan2((p - f.o).dot(f.y), (p - f.o).dot(f.x))
                    val increasing = sameSense == forward
                    var d = if (increasing) ang(b) - ang(a) else ang(a) - ang(b)
                    d = ((d % (2 * PI)) + 2 * PI) % (2 * PI)
                    if (d < 1e-9 && (a - b).dot(a - b) < 1e-12) d = 2 * PI
                    val n = max(1, ceil(d / (PI / 12)).toInt())
                    return (0 until n).map { k ->
                        val t = ang(a) + (if (increasing) 1 else -1) * d * k / n
                        f.o + f.x * (r * cos(t)) + f.y * (r * sin(t))
                    }
                }
            }
            return listOf(a)
        }

        fun loop(bound: Entity?): List<V> {
            val l = ref(bound?.args?.getOrNull(1))?.takeIf { it.type == "EDGE_LOOP" } ?: return emptyList()
            return (l.args.getOrNull(1) as? Arg.Items)?.list.orEmpty().flatMap { r -> ref(r)?.let { edgePoints(it) } ?: emptyList() }
        }

        val tris = ModelImport.Tris()
        fun add(a: V, b: V, c: V) {
            // CAD is Z-up; the viewer is Y-up.
            fun f(v: V) = floatArrayOf(v.x.toFloat(), v.z.toFloat(), (-v.y).toFloat())
            tris.add(f(a), f(b), f(c))
        }
        var used = 0; var skipped = 0
        for (face in ents.values.filter { it.type == "ADVANCED_FACE" || it.type == "FACE_SURFACE" }) {
            if (tris.count > maxTriangles) throw IllegalArgumentException("STEP model has more than $maxTriangles triangles")
            val bounds = (face.args.getOrNull(1) as? Arg.Items)?.list.orEmpty().mapNotNull { ref(it) }
            val outer = bounds.firstOrNull { it.type == "FACE_OUTER_BOUND" } ?: bounds.firstOrNull()
            val surface = ref(face.args.getOrNull(2))
            val pts = loop(outer)
            if (outer == null || pts.size < 3 || surface == null) { skipped++; continue }
            when (surface.type) {
                "PLANE" -> {
                    val f = frame(surface.args.getOrNull(1))
                    if (f == null) { skipped++; continue }
                    val flat = pts.map { Point((it - f.o).dot(f.x), (it - f.o).dot(f.y)) }
                    if (abs(Outlines.area(flat)) < 1e-9) { skipped++; continue }
                    val idx = try { Outlines.triangulate(flat) } catch (e: RuntimeException) { skipped++; continue }
                    idx.forEach { (a, b, c) -> add(pts[a], pts[b], pts[c]) }
                    used++
                }
                "CYLINDRICAL_SURFACE" -> {
                    val f = frame(surface.args.getOrNull(1)); val r = (surface.args.getOrNull(2) as? Arg.Num)?.v?.times(unit)
                    if (f == null || r == null || r <= 0) { skipped++; continue }
                    // Unwrap the angle along the loop so a seam does not jump by 2 pi.
                    var prev = 0.0; var first = true
                    val thetas = pts.map { p ->
                        var t = atan2((p - f.o).dot(f.y), (p - f.o).dot(f.x))
                        if (!first) { while (t - prev > PI) t -= 2 * PI; while (t - prev < -PI) t += 2 * PI }
                        first = false; prev = t; t
                    }
                    val zs = pts.map { (it - f.o).dot(f.z) }
                    val t0 = thetas.min(); var t1 = thetas.max()
                    if (t1 - t0 < 1e-6) { skipped++; continue }
                    if (t1 - t0 > 2 * PI - 1e-3 || (t1 - t0) > 2 * PI) t1 = t0 + 2 * PI
                    val z0 = zs.min(); val z1 = zs.max()
                    val n = max(3, ceil((t1 - t0) / (PI / 18)).toInt())
                    fun at(t: Double, z: Double) = f.o + f.x * (r * cos(t)) + f.y * (r * sin(t)) + f.z * z
                    for (k in 0 until n) {
                        val ta = t0 + (t1 - t0) * k / n; val tb = t0 + (t1 - t0) * (k + 1) / n
                        add(at(ta, z0), at(tb, z0), at(tb, z1)); add(at(ta, z0), at(tb, z1), at(ta, z1))
                    }
                    used++
                }
                else -> skipped++
            }
        }
        require(tris.count > 0) { "No planar or cylindrical faces found in the STEP file (use STL, OBJ or GLB for this model)" }
        return Result(listOf(Mesh(tris.data.toFloatArray(), rgb)), used, skipped)
    }
}
