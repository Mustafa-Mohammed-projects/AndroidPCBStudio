package com.pcbstudio.engine.render3d

import com.pcbstudio.engine.pour.PourGeometry
import com.pcbstudio.domain.model.*
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Flat-shaded triangle soup. [data] holds x,y,z,nx,ny,nz per vertex; Y is up; units are mm. */
class Mesh(val data: FloatArray, val rgb: Int) {
    val vertexCount: Int get() = data.size / 6
}

/** Builds meshes procedurally from footprint dimensions. */
object MeshFactory {
    private class Builder {
        val out = ArrayList<Float>()
        fun triangle(a: FloatArray, b: FloatArray, c: FloatArray) {
            val u = FloatArray(3) { b[it] - a[it] }
            val v = FloatArray(3) { c[it] - a[it] }
            val n = floatArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
            val len = kotlin.math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]).takeIf { it > 0f } ?: 1f
            listOf(a, b, c).forEach { p -> p.forEach { out += it }; n.forEach { out += it / len } }
        }
        /** Corners counter-clockwise as seen from outside. */
        fun quad(a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray) { triangle(a, b, c); triangle(a, c, d) }
    }

    private fun v(x: Double, y: Double, z: Double) = floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat())

    /** Axis-aligned box with minimum corner (x,y,z) and size (w,h,d). */
    fun box(x: Double, y: Double, z: Double, w: Double, h: Double, d: Double, rgb: Int): Mesh {
        val b = Builder()
        val x1 = x + w; val y1 = y + h; val z1 = z + d
        b.quad(v(x, y1, z), v(x, y1, z1), v(x1, y1, z1), v(x1, y1, z))
        b.quad(v(x, y, z), v(x1, y, z), v(x1, y, z1), v(x, y, z1))
        b.quad(v(x, y, z1), v(x1, y, z1), v(x1, y1, z1), v(x, y1, z1))
        b.quad(v(x, y, z), v(x, y1, z), v(x1, y1, z), v(x1, y, z))
        b.quad(v(x1, y, z), v(x1, y1, z), v(x1, y1, z1), v(x1, y, z1))
        b.quad(v(x, y, z), v(x, y, z1), v(x, y1, z1), v(x, y1, z))
        return Mesh(b.out.toFloatArray(), rgb)
    }

    /** Vertical cylinder standing on y = [y]. */
    fun cylinder(cx: Double, y: Double, cz: Double, radius: Double, height: Double, rgb: Int, sides: Int = 24): Mesh {
        val b = Builder()
        for (i in 0 until sides) {
            val a0 = 2 * Math.PI * i / sides
            val a1 = 2 * Math.PI * (i + 1) / sides
            val x0 = cx + radius * cos(a0); val z0 = cz + radius * sin(a0)
            val x1 = cx + radius * cos(a1); val z1 = cz + radius * sin(a1)
            b.quad(v(x0, y, z0), v(x0, y + height, z0), v(x1, y + height, z1), v(x1, y, z1))
            b.triangle(v(cx, y + height, cz), v(x1, y + height, z1), v(x0, y + height, z0))
            b.triangle(v(cx, y, cz), v(x0, y, z0), v(x1, y, z1))
        }
        return Mesh(b.out.toFloatArray(), rgb)
    }

    /** Detailed model of a library component (or its imported meshes), centred on the origin. */
    fun component(c: Component): List<Mesh> = ComponentModels.build(c)

    /** A readable trace colour for a board with solder mask [maskRgb]: lighter on dark masks, darker on light ones. */
    fun contrastTrace(maskRgb: Int): Int {
        val r = maskRgb shr 16 and 0xFF; val g = maskRgb shr 8 and 0xFF; val b = maskRgb and 0xFF
        val light = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255 > 0.6
        fun mix(c: Int) = if (light) (c * 0.45).toInt() else (c + (255 - c) * 0.6).toInt()
        return (mix(r) shl 16) or (mix(g) shl 8) or mix(b)
    }

    /** Triangle whose normal points towards [n] (the vertex order is flipped when needed). */
    private fun Builder.facing(a: FloatArray, b: FloatArray, c: FloatArray, n: FloatArray) {
        val u = FloatArray(3) { b[it] - a[it] }
        val w = FloatArray(3) { c[it] - a[it] }
        val nx = u[1] * w[2] - u[2] * w[1]; val ny = u[2] * w[0] - u[0] * w[2]; val nz = u[0] * w[1] - u[1] * w[0]
        if (nx * n[0] + ny * n[1] + nz * n[2] >= 0f) triangle(a, b, c) else triangle(a, c, b)
    }

    /** Flat polygon at height [y] facing up or down. Corners are (x, z) pairs in the board plane. */
    private fun plate(poly: List<Point>, y: Double, up: Boolean, rgb: Int): Mesh {
        val b = Builder()
        val n = floatArrayOf(0f, if (up) 1f else -1f, 0f)
        for ((i, j, k) in Outlines.triangulate(poly)) b.facing(v(poly[i].x, y, poly[i].y), v(poly[j].x, y, poly[j].y), v(poly[k].x, y, poly[k].y), n)
        return Mesh(b.out.toFloatArray(), rgb)
    }

    private fun disc(c: Point, r: Double, y: Double, up: Boolean, rgb: Int, sides: Int = 16): Mesh =
        plate((0 until sides).map { Point(c.x + r * cos(2 * Math.PI * it / sides), c.y + r * sin(2 * Math.PI * it / sides)) }, y, up, rgb)

    /** Flat strip along [s] with width [width], plus round caps. */
    private fun stroke(s: Segment, width: Double, y: Double, up: Boolean, rgb: Int): List<Mesh> {
        val len = s.a.distanceTo(s.b)
        val caps = listOf(disc(s.a, width / 2, y, up, rgb, 10), disc(s.b, width / 2, y, up, rgb, 10))
        if (len < 1e-6) return caps.take(1)
        val dx = s.b.x - s.a.x; val dz = s.b.y - s.a.y
        val ox = -dz / len * width / 2; val oz = dx / len * width / 2
        val quad = plate(listOf(Point(s.a.x + ox, s.a.y + oz), Point(s.b.x + ox, s.b.y + oz), Point(s.b.x - ox, s.b.y - oz), Point(s.a.x - ox, s.a.y - oz)), y, up, rgb)
        return caps + quad
    }

    /** Substrate with the board outline as its footprint. */
    private fun substrate(poly: List<Point>, thickness: Double, rgb: Int): Mesh {
        val top = plate(poly, 0.0, true, rgb); val bottom = plate(poly, -thickness, false, rgb)
        val b = Builder()
        for (i in poly.indices) {
            val p = poly[i]; val q = poly[(i + 1) % poly.size]
            val len = p.distanceTo(q).takeIf { it > 1e-9 } ?: continue
            // Outward normal for a counter-clockwise outline (math orientation) is to the right of the edge.
            val sign = if (Outlines.area(poly) >= 0) 1.0 else -1.0
            val n = floatArrayOf((sign * (q.y - p.y) / len).toFloat(), 0f, (-sign * (q.x - p.x) / len).toFloat())
            val a0 = v(p.x, -thickness, p.y); val b0 = v(q.x, -thickness, q.y); val b1 = v(q.x, 0.0, q.y); val a1 = v(p.x, 0.0, p.y)
            b.facing(a0, b0, b1, n); b.facing(a0, b1, a1, n)
        }
        return Mesh(top.data + bottom.data + b.out.toFloatArray(), rgb)
    }

    /**
     * Substrate plus top and bottom copper (traces, pours, pads, vias). Inner layers are hidden inside the substrate.
     * Trace colour: the trace's own, else the board's, else [traceRgb]. Pours use the board trace colour.
     */
    fun board(board: Board, thickness: Double = board.stackup.thickness, maskRgb: Int = 0x0B6B3A, traceRgb: Int = 0xC9A227, padRgb: Int = 0xD4AF37): List<Mesh> {
        val poly = board.polygon
        val out = mutableListOf(substrate(poly, thickness, maskRgb))
        val last = board.copperLayers - 1
        val defaultTrace = board.traceColor ?: traceRgb
        // Heights above the substrate face, measured outwards: pour, pour gaps, traces, pads.
        fun level(layer: Int, h: Double) = if (layer == 0) h else -thickness - h

        for (layer in listOf(0, last).distinct()) {
            val up = layer == 0
            for (pour in board.pours.filter { it.layer == layer }) {
                out += plate(poly, level(layer, 0.015), up, defaultTrace)
                val gap = level(layer, 0.02)
                val clr = board.clearanceOf(pour)
                for (i in poly.indices) out += stroke(Segment(poly[i], poly[(i + 1) % poly.size]), 2 * board.rules.edgeClearance, gap, up, maskRgb)
                for (p in board.pads.filter { pour.clears(it.net) && it.isOn(layer) }) out += disc(p.center, p.radius + clr, gap, up, maskRgb, 20)
                for (vi in board.vias.filter { pour.clears(it.net) && it.isOn(layer) }) out += disc(vi.center, vi.diameter / 2 + clr, gap, up, maskRgb, 20)
                for (t in board.traces.filter { pour.clears(it.net) && it.layer == layer }) out += stroke(t.segment, t.width + 2 * clr, gap, up, maskRgb)
                for (b in PourGeometry.islands(board, pour)) out += plate(b.corners, gap, up, maskRgb)
                for (th in PourGeometry.thermals(board, pour)) {
                    out += disc(th.center, th.clearRadius, gap, up, maskRgb, 20)
                    for (s in th.spokes) out += stroke(s, th.spokeWidth, level(layer, 0.025), up, defaultTrace)
                }
            }
            for (t in board.traces.filter { it.layer == layer }) out += stroke(t.segment, t.width, level(layer, 0.035), up, t.color ?: defaultTrace)
            for (p in board.pads.filter { it.isOn(layer) && !it.npth }) out += disc(p.center, p.diameter / 2, level(layer, 0.045), up, padRgb)
        }
        val hole = 0x101012
        board.pads.filter { it.isThroughHole }.forEach { p ->
            out += disc(p.center, p.drill / 2, level(0, 0.05), true, hole, 14)
            out += disc(p.center, p.drill / 2, level(last, 0.05), false, hole, 14)
        }
        board.vias.forEach { vi ->
            out += disc(vi.center, vi.diameter / 2, level(0, 0.045), true, padRgb)
            out += disc(vi.center, vi.diameter / 2, level(last, 0.045), false, padRgb)
            out += disc(vi.center, vi.drill / 2, level(0, 0.05), true, hole, 10)
            out += disc(vi.center, vi.drill / 2, level(last, 0.05), false, hole, 10)
        }
        return merged(out)
    }

    /** One mesh per colour: far fewer draw calls for boards with hundreds of pads and traces. */
    private fun merged(meshes: List<Mesh>): List<Mesh> =
        meshes.groupBy { it.rgb }.map { (rgb, list) ->
            val all = FloatArray(list.sumOf { it.data.size })
            var at = 0
            for (m in list) { m.data.copyInto(all, at); at += m.data.size }
            Mesh(all, rgb)
        }
}

/** Serialises meshes to GLB, binary STL and OBJ. */
object ModelExporter {
    private fun f(v: Float) = String.format(Locale.US, "%.6f", v)
    private fun linear(channel: Int) = Math.pow(channel / 255.0, 2.2).toFloat()

    /** glTF 2.0 binary with one PBR material per mesh. glTF uses metres, so mm are scaled down. */
    fun glb(meshes: List<Mesh>): ByteArray {
        val list = meshes.filter { it.vertexCount > 0 }
        require(list.isNotEmpty()) { "Nothing to export" }
        val bin = ByteBuffer.allocate(list.sumOf { it.data.size * 4 }).order(ByteOrder.LITTLE_ENDIAN)
        val views = mutableListOf<String>()
        val accessors = mutableListOf<String>()
        val materials = mutableListOf<String>()
        val prims = mutableListOf<String>()
        list.forEachIndexed { i, m ->
            val offset = bin.position()
            val lo = FloatArray(3) { Float.MAX_VALUE }
            val hi = FloatArray(3) { -Float.MAX_VALUE }
            for (n in 0 until m.vertexCount) {
                for (k in 0 until 6) {
                    var value = m.data[n * 6 + k]
                    if (k < 3) {
                        value *= 0.001f
                        lo[k] = minOf(lo[k], value); hi[k] = maxOf(hi[k], value)
                    }
                    bin.putFloat(value)
                }
            }
            views += """{"buffer":0,"byteOffset":$offset,"byteLength":${m.data.size * 4},"byteStride":24,"target":34962}"""
            accessors += """{"bufferView":$i,"byteOffset":0,"componentType":5126,"count":${m.vertexCount},"type":"VEC3","min":[${lo.joinToString(",")}],"max":[${hi.joinToString(",")}]}"""
            accessors += """{"bufferView":$i,"byteOffset":12,"componentType":5126,"count":${m.vertexCount},"type":"VEC3"}"""
            val color = listOf(16, 8, 0).joinToString(",") { f(linear(m.rgb shr it and 0xFF)) }
            materials += """{"pbrMetallicRoughness":{"baseColorFactor":[$color,1],"metallicFactor":0.2,"roughnessFactor":0.6}}"""
            prims += """{"attributes":{"POSITION":${i * 2},"NORMAL":${i * 2 + 1}},"material":$i}"""
        }
        var json = """{"asset":{"version":"2.0","generator":"AndroidPCBStudio"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],"meshes":[{"primitives":[${prims.joinToString(",")}]}],"materials":[${materials.joinToString(",")}],"accessors":[${accessors.joinToString(",")}],"bufferViews":[${views.joinToString(",")}],"buffers":[{"byteLength":${bin.capacity()}}]}"""
        json = json.padEnd((json.length + 3) / 4 * 4, ' ')
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val total = 12 + 8 + jsonBytes.size + 8 + bin.capacity()
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67).putInt(2).putInt(total)
        out.putInt(jsonBytes.size).putInt(0x4E4F534A).put(jsonBytes)
        out.putInt(bin.capacity()).putInt(0x004E4942).put(bin.array())
        return out.array()
    }

    /** Binary STL in millimetres. */
    fun stl(meshes: List<Mesh>): ByteArray {
        val triangles = meshes.sumOf { it.vertexCount / 3 }
        val buf = ByteBuffer.allocate(84 + triangles * 50).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(80)
        buf.putInt(triangles)
        for (m in meshes) for (t in 0 until m.vertexCount / 3) {
            val base = t * 18
            for (k in 3 until 6) buf.putFloat(m.data[base + k])
            for (vertex in 0 until 3) for (k in 0 until 3) buf.putFloat(m.data[base + vertex * 6 + k])
            buf.putShort(0)
        }
        return ByteArrayOutputStream().apply { write(buf.array()) }.toByteArray()
    }

    /** Wavefront OBJ geometry (no materials). */
    fun obj(meshes: List<Mesh>): String = buildString {
        var next = 1
        meshes.forEachIndexed { i, m ->
            appendLine("o mesh$i")
            for (n in 0 until m.vertexCount) {
                appendLine("v ${f(m.data[n * 6])} ${f(m.data[n * 6 + 1])} ${f(m.data[n * 6 + 2])}")
                appendLine("vn ${f(m.data[n * 6 + 3])} ${f(m.data[n * 6 + 4])} ${f(m.data[n * 6 + 5])}")
            }
            for (t in 0 until m.vertexCount / 3) {
                val a = next + t * 3
                appendLine("f $a//$a ${a + 1}//${a + 1} ${a + 2}//${a + 2}")
            }
            next += m.vertexCount
        }
    }
}
