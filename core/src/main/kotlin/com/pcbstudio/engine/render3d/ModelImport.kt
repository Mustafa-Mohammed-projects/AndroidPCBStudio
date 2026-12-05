package com.pcbstudio.engine.render3d

import com.pcbstudio.utils.Json
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/** Reads GLB (binary glTF 2.0) and Wavefront OBJ into [Mesh]es in millimetres, Y up. */
object ModelImport {
    /** Upper bound that keeps a hostile or huge file from exhausting memory. */
    const val MAX_TRIANGLES = 400_000

    internal class Tris {
        val data = ArrayList<Float>()
        var count = 0
        fun add(a: FloatArray, b: FloatArray, c: FloatArray) {
            if (++count > MAX_TRIANGLES) throw IllegalArgumentException("Model has more than $MAX_TRIANGLES triangles")
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: 1f
            nx /= len; ny /= len; nz /= len
            for (p in arrayOf(a, b, c)) { data += p[0]; data += p[1]; data += p[2]; data += nx; data += ny; data += nz }
        }
    }

    /** @param z Z-up files (most CAD) are rotated to Y up. @param unitMm millimetres per file unit. */
    fun obj(text: String, rgb: Int, unitMm: Double = 1.0, zUp: Boolean = false): List<Mesh> {
        val verts = ArrayList<FloatArray>()
        val tris = Tris()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("v ")) {
                val t = line.split(Regex("\\s+"))
                require(t.size >= 4) { "OBJ: bad vertex" }
                val x = t[1].toFloat() * unitMm.toFloat(); val y = t[2].toFloat() * unitMm.toFloat(); val z = t[3].toFloat() * unitMm.toFloat()
                verts += if (zUp) floatArrayOf(x, z, -y) else floatArrayOf(x, y, z)
            } else if (line.startsWith("f ")) {
                val ids = line.substring(2).trim().split(Regex("\\s+")).map {
                    val n = it.substringBefore('/').toInt()
                    (if (n < 0) verts.size + n else n - 1).also { i -> require(i in verts.indices) { "OBJ: face index out of range" } }
                }
                for (k in 1 until ids.size - 1) tris.add(verts[ids[0]], verts[ids[k]], verts[ids[k + 1]])
            }
        }
        require(tris.count > 0) { "OBJ has no faces" }
        return listOf(Mesh(tris.data.toFloatArray(), rgb))
    }

    /**
     * Binary or ASCII STL. STL has no colour, so [rgb] is used. @param zUp most CAD exports are Z-up and get rotated
     * to Y up. @param unitMm millimetres per file unit (STL files are almost always in mm).
     */
    fun stl(bytes: ByteArray, rgb: Int, unitMm: Double = 1.0, zUp: Boolean = true): List<Mesh> {
        val tris = Tris()
        val k = unitMm.toFloat()
        fun v(x: Float, y: Float, z: Float) = if (zUp) floatArrayOf(x * k, z * k, -y * k) else floatArrayOf(x * k, y * k, z * k)
        val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val binaryCount = if (bytes.size >= 84) bb.getInt(80).toLong() and 0xFFFFFFFFL else -1L
        if (binaryCount >= 0 && 84 + binaryCount * 50 == bytes.size.toLong()) {
            require(binaryCount <= MAX_TRIANGLES) { "Model has more than $MAX_TRIANGLES triangles" }
            var o = 84
            repeat(binaryCount.toInt()) {
                val p = (0 until 3).map { i ->
                    val b = o + 12 + i * 12
                    v(bb.getFloat(b), bb.getFloat(b + 4), bb.getFloat(b + 8))
                }
                require(p.all { a -> a.all { it.isFinite() } }) { "STL: bad number" }
                tris.add(p[0], p[1], p[2])
                o += 50
            }
        } else {
            val text = String(bytes, Charsets.US_ASCII)
            require(text.trimStart().startsWith("solid")) { "STL: not a binary or ASCII STL file" }
            val pts = ArrayList<FloatArray>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (!line.startsWith("vertex")) continue
                val t = line.split(Regex("\\s+"))
                require(t.size >= 4) { "STL: bad vertex" }
                val p = v(t[1].toFloat(), t[2].toFloat(), t[3].toFloat())
                require(p.all { it.isFinite() }) { "STL: bad number" }
                pts += p
                if (pts.size == 3) { tris.add(pts[0], pts[1], pts[2]); pts.clear() }
            }
        }
        require(tris.count > 0) { "STL has no triangles" }
        return listOf(Mesh(tris.data.toFloatArray(), rgb))
    }

    private fun srgb(linear: Double) = (linear.coerceIn(0.0, 1.0).pow(1 / 2.2) * 255 + 0.5).toInt().coerceIn(0, 255)

    private fun num(v: Any?): Double = (v as? Double) ?: throw IllegalArgumentException("GLB: expected a number")
    @Suppress("UNCHECKED_CAST") private fun obj(v: Any?) = v as? Map<String, Any?> ?: throw IllegalArgumentException("GLB: expected an object")
    @Suppress("UNCHECKED_CAST") private fun list(v: Any?) = v as? List<Any?> ?: emptyList()

    private fun mul(a: DoubleArray, b: DoubleArray): DoubleArray { // column-major 4x4
        val r = DoubleArray(16)
        for (c in 0 until 4) for (rw in 0 until 4) { var s = 0.0; for (k in 0 until 4) s += a[k * 4 + rw] * b[c * 4 + k]; r[c * 4 + rw] = s }
        return r
    }

    private fun nodeMatrix(n: Map<String, Any?>): DoubleArray {
        (n["matrix"] as? List<*>)?.let { m -> if (m.size == 16) return DoubleArray(16) { num(m[it]) } }
        val t = (n["translation"] as? List<*>)?.map { num(it) } ?: listOf(0.0, 0.0, 0.0)
        val q = (n["rotation"] as? List<*>)?.map { num(it) } ?: listOf(0.0, 0.0, 0.0, 1.0)
        val s = (n["scale"] as? List<*>)?.map { num(it) } ?: listOf(1.0, 1.0, 1.0)
        val (x, y, z, w) = q
        val r = doubleArrayOf(
            1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0.0,
            2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0.0,
            2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0.0,
            0.0, 0.0, 0.0, 1.0,
        )
        for (c in 0 until 3) for (rw in 0 until 3) r[c * 4 + rw] *= s[c]
        r[12] = t[0]; r[13] = t[1]; r[14] = t[2]
        return r
    }

    /**
     * Reads triangle primitives of every mesh reachable from the default scene, applying node transforms.
     * Colours come from `baseColorFactor`; textures are ignored.
     * @param unitMm millimetres per file unit (glTF is in metres, so 1000).
     */
    fun glb(bytes: ByteArray, unitMm: Double = 1000.0): List<Mesh> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size >= 20 && buf.getInt(0) == 0x46546C67) { "Not a GLB file" }
        require(buf.getInt(4) == 2) { "Only glTF 2.0 is supported" }
        var json: String? = null
        var bin: ByteBuffer? = null
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val len = buf.getInt(pos); val type = buf.getInt(pos + 4)
            require(len >= 0 && pos + 8 + len <= bytes.size) { "GLB: truncated chunk" }
            if (type == 0x4E4F534A) json = String(bytes, pos + 8, len, Charsets.UTF_8)
            if (type == 0x004E4942 && bin == null) bin = ByteBuffer.wrap(bytes, pos + 8, len).slice().order(ByteOrder.LITTLE_ENDIAN)
            pos += 8 + len + ((4 - len % 4) % 4)
        }
        val root = obj(Json.parse(requireNotNull(json) { "GLB: no JSON chunk" }))
        val data = requireNotNull(bin) { "GLB: no binary chunk (external buffers are not supported)" }
        val accessors = list(root["accessors"]).map(::obj)
        val views = list(root["bufferViews"]).map(::obj)
        val meshes = list(root["meshes"]).map(::obj)
        val materials = list(root["materials"]).map(::obj)
        val nodes = list(root["nodes"]).map(::obj)

        fun readFloats(acc: Map<String, Any?>, comps: Int): Array<FloatArray> {
            require(acc["sparse"] == null) { "GLB: sparse accessors are not supported" }
            require(num(acc["componentType"]).toInt() == 5126) { "GLB: positions must be float" }
            val view = views[num(acc["bufferView"]).toInt()]
            val count = num(acc["count"]).toInt()
            val stride = (view["byteStride"] as? Double)?.toInt() ?: (comps * 4)
            val base = ((view["byteOffset"] as? Double)?.toInt() ?: 0) + ((acc["byteOffset"] as? Double)?.toInt() ?: 0)
            require(count >= 0 && base >= 0 && base + (count - 1).coerceAtLeast(0) * stride + comps * 4 <= data.limit()) { "GLB: accessor out of range" }
            return Array(count) { i -> FloatArray(comps) { k -> data.getFloat(base + i * stride + k * 4) } }
        }

        fun readIndices(acc: Map<String, Any?>): IntArray {
            val view = views[num(acc["bufferView"]).toInt()]
            val count = num(acc["count"]).toInt()
            val type = num(acc["componentType"]).toInt()
            val size = when (type) { 5121 -> 1; 5123 -> 2; 5125 -> 4; else -> throw IllegalArgumentException("GLB: bad index type") }
            val base = ((view["byteOffset"] as? Double)?.toInt() ?: 0) + ((acc["byteOffset"] as? Double)?.toInt() ?: 0)
            require(count >= 0 && base >= 0 && base + count * size <= data.limit()) { "GLB: indices out of range" }
            return IntArray(count) { i ->
                when (size) { 1 -> data.get(base + i).toInt() and 0xFF; 2 -> data.getShort(base + i * 2).toInt() and 0xFFFF; else -> data.getInt(base + i * 4) }
            }
        }

        val byColor = LinkedHashMap<Int, Tris>()
        fun emit(meshIndex: Int, m: DoubleArray) {
            for (prim in list(meshes[meshIndex]["primitives"]).map(::obj)) {
                if (((prim["mode"] as? Double)?.toInt() ?: 4) != 4) continue
                val attrs = obj(prim["attributes"])
                val pos = readFloats(accessors[num(attrs["POSITION"]).toInt()], 3)
                val idx = (prim["indices"] as? Double)?.let { readIndices(accessors[it.toInt()]) } ?: IntArray(pos.size) { it }
                val mat = (prim["material"] as? Double)?.let { materials.getOrNull(it.toInt()) }
                val f = (mat?.get("pbrMetallicRoughness") as? Map<*, *>)?.get("baseColorFactor") as? List<*>
                val rgb = if (f != null && f.size >= 3) (srgb(num(f[0])) shl 16) or (srgb(num(f[1])) shl 8) or srgb(num(f[2])) else 0x9AA0A6
                val tris = byColor.getOrPut(rgb) { Tris() }
                val world = pos.map { p ->
                    val x = p[0].toDouble(); val y = p[1].toDouble(); val z = p[2].toDouble()
                    floatArrayOf(
                        ((m[0] * x + m[4] * y + m[8] * z + m[12]) * unitMm).toFloat(),
                        ((m[1] * x + m[5] * y + m[9] * z + m[13]) * unitMm).toFloat(),
                        ((m[2] * x + m[6] * y + m[10] * z + m[14]) * unitMm).toFloat(),
                    )
                }
                for (t in 0 until idx.size / 3) {
                    val a = idx[t * 3]; val b = idx[t * 3 + 1]; val c = idx[t * 3 + 2]
                    require(a in world.indices && b in world.indices && c in world.indices) { "GLB: index out of range" }
                    tris.add(world[a], world[b], world[c])
                }
            }
        }

        val identity = DoubleArray(16).also { it[0] = 1.0; it[5] = 1.0; it[10] = 1.0; it[15] = 1.0 }
        fun walk(i: Int, parent: DoubleArray, depth: Int) {
            require(depth < 64 && i in nodes.indices) { "GLB: bad node tree" }
            val n = nodes[i]
            val m = mul(parent, nodeMatrix(n))
            (n["mesh"] as? Double)?.let { emit(it.toInt(), m) }
            list(n["children"]).forEach { walk(num(it).toInt(), m, depth + 1) }
        }
        val scenes = list(root["scenes"]).map(::obj)
        val sceneIndex = (root["scene"] as? Double)?.toInt() ?: 0
        val roots = scenes.getOrNull(sceneIndex)?.let { list(it["nodes"]).map { n -> num(n).toInt() } }
        if (roots != null) roots.forEach { walk(it, identity, 0) }
        else if (nodes.isEmpty()) meshes.indices.forEach { emit(it, identity) }
        else nodes.indices.forEach { walk(it, identity, 0) }
        require(byColor.isNotEmpty()) { "GLB: no triangle geometry" }
        return byColor.map { (rgb, t) -> Mesh(t.data.toFloatArray(), rgb) }
    }

    /** Shifts [meshes] so the model sits centred over the origin (X, Z) with its underside at [baseY]. */
    fun centered(meshes: List<Mesh>, baseY: Double = 0.1): List<Mesh> {
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (m in meshes) for (i in 0 until m.vertexCount) {
            val x = m.data[i * 6]; val y = m.data[i * 6 + 1]; val z = m.data[i * 6 + 2]
            minX = minOf(minX, x); maxX = maxOf(maxX, x); minY = minOf(minY, y); minZ = minOf(minZ, z); maxZ = maxOf(maxZ, z)
        }
        val dx = -(minX + maxX) / 2; val dz = -(minZ + maxZ) / 2; val dy = baseY.toFloat() - minY
        return meshes.map { m ->
            val out = m.data.copyOf()
            for (i in 0 until m.vertexCount) { out[i * 6] += dx; out[i * 6 + 1] += dy; out[i * 6 + 2] += dz }
            Mesh(out, m.rgb)
        }
    }
}
