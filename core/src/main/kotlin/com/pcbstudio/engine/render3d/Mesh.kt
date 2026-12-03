package com.pcbstudio.engine.render3d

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

    /** Body plus metal terminals for a library component, centred on the origin. */
    fun component(c: Component): List<Mesh> {
        val f = c.footprint
        val body = when (c.model3d.shape) {
            BodyShape.BOX -> box(-f.bodyWidth / 2, 0.1, -f.bodyDepth / 2, f.bodyWidth, f.bodyHeight, f.bodyDepth, c.model3d.rgb)
            BodyShape.CYLINDER -> cylinder(0.0, 0.1, 0.0, f.bodyWidth / 2, f.bodyHeight, c.model3d.rgb)
        }
        val metal = f.pads.map { p ->
            val s = p.diameter * 0.6
            val bottom = if (p.drill > 0) -2.5 else 0.0
            box(p.offset.x - s / 2, bottom, p.offset.y - s / 2, s, 0.25 - bottom, s, 0xC0C0C8)
        }
        return listOf(body) + metal
    }

    /** Substrate plus top and bottom copper. Inner layers are hidden inside the substrate. */
    fun board(board: Board, thickness: Double = 1.6, maskRgb: Int = 0x0B6B3A, traceRgb: Int = 0xC9A227, padRgb: Int = 0xD4AF37): List<Mesh> {
        val out = mutableListOf(box(0.0, -thickness, 0.0, board.width, thickness, board.height, maskRgb))
        fun surface(layer: Int) = if (layer == 0) 0.0 else -thickness - 0.035
        board.traces.filter { it.layer == 0 || it.layer == board.copperLayers - 1 }.forEach {
            out += strip(it.segment, it.width, surface(it.layer), traceRgb)
        }
        board.pads.forEach { p ->
            for (l in listOf(0, board.copperLayers - 1)) if (p.isOn(l)) {
                out += cylinder(p.center.x, surface(l), p.center.y, p.diameter / 2, 0.04, padRgb, 16)
            }
        }
        return out
    }

    private fun strip(s: Segment, width: Double, y: Double, rgb: Int): Mesh {
        val dx = s.b.x - s.a.x; val dz = s.b.y - s.a.y
        val len = hypot(dx, dz).takeIf { it > 0 } ?: return box(s.a.x, y, s.a.y, 0.0, 0.0, 0.0, rgb)
        val ox = -dz / len * width / 2; val oz = dx / len * width / 2
        val b = Builder()
        val top = y + 0.035
        b.quad(v(s.a.x + ox, top, s.a.y + oz), v(s.b.x + ox, top, s.b.y + oz),
            v(s.b.x - ox, top, s.b.y - oz), v(s.a.x - ox, top, s.a.y - oz))
        return Mesh(b.out.toFloatArray(), rgb)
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
