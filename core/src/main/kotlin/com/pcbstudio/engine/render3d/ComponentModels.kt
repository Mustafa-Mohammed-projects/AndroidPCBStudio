package com.pcbstudio.engine.render3d

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.render2d.ResistorCode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Detailed procedural 3D bodies: bevelled plastic, revolved cans and domes, colour-banded resistors, real leads
 * (through-hole legs, gull wings, end caps) and raised markings. Every shape is built from the footprint
 * dimensions, so it always matches the pads. Units mm, Y up, origin at the footprint centre, board top at y = 0.
 */
internal object ComponentModels {
    private const val METAL = 0xC9CCD1
    private const val GOLD = 0xD4AF37
    private const val BLACK = 0x1B1B1D
    private const val LEG_DEPTH = -2.6

    // ---- tiny geometry kit -------------------------------------------------------------------------------------
    private class Tri {
        val out = ArrayList<Float>()
        fun tri(a: DoubleArray, b: DoubleArray, c: DoubleArray) {
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val l = sqrt(nx * nx + ny * ny + nz * nz).let { if (it > 1e-12) it else 1.0 }
            nx /= l; ny /= l; nz /= l
            for (p in arrayOf(a, b, c)) {
                out += p[0].toFloat(); out += p[1].toFloat(); out += p[2].toFloat()
                out += nx.toFloat(); out += ny.toFloat(); out += nz.toFloat()
            }
        }
        fun quad(a: DoubleArray, b: DoubleArray, c: DoubleArray, d: DoubleArray) { tri(a, b, c); tri(a, c, d) }
        fun mesh(rgb: Int) = Mesh(out.toFloatArray(), rgb)
    }

    private fun p(x: Double, y: Double, z: Double) = doubleArrayOf(x, y, z)

    /** Box between two corners. */
    fun box(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, rgb: Int): Mesh =
        MeshFactory.box(min(x0, x1), min(y0, y1), min(z0, z1), abs(x1 - x0), abs(y1 - y0), abs(z1 - z0), rgb)

    /** Plastic body with sloped sides: [w] x [d] at the bottom, narrowed by [inset] on every side at the top. */
    fun taperBox(cx: Double, cz: Double, y0: Double, y1: Double, w: Double, d: Double, inset: Double, rgb: Int): Mesh {
        val t = Tri()
        val hx = w / 2; val hz = d / 2; val ix = max(hx - inset, 0.01); val iz = max(hz - inset, 0.01)
        val b = listOf(p(cx - hx, y0, cz - hz), p(cx + hx, y0, cz - hz), p(cx + hx, y0, cz + hz), p(cx - hx, y0, cz + hz))
        val u = listOf(p(cx - ix, y1, cz - iz), p(cx + ix, y1, cz - iz), p(cx + ix, y1, cz + iz), p(cx - ix, y1, cz + iz))
        for (i in 0 until 4) { val j = (i + 1) % 4; t.quad(b[i], u[i], u[j], b[j]) }
        t.quad(u[0], u[3], u[2], u[1])
        return t.mesh(rgb)
    }

    /** Body with a bevelled top: vertical walls up to y1 - [r], then a 45 degree chamfer. */
    fun bevelBox(cx: Double, cz: Double, y0: Double, y1: Double, w: Double, d: Double, r: Double, rgb: Int): List<Mesh> {
        val rr = min(r, min(y1 - y0, min(w, d) / 3))
        return listOf(
            MeshFactory.box(cx - w / 2, y0, cz - d / 2, w, y1 - rr - y0, d, rgb),
            taperBox(cx, cz, y1 - rr, y1, w, d, rr, rgb),
        )
    }

    /**
     * Surface of revolution. [profile] holds (radius, position along the axis) pairs; [axis] is 'x', 'y' or 'z'
     * and (cx, cy, cz) the centre of the axis start.
     */
    fun lathe(profile: List<Pair<Double, Double>>, rgb: Int, axis: Char, cx: Double, cy: Double, cz: Double, sides: Int = 28): Mesh {
        val t = Tri()
        fun at(r: Double, h: Double, a: Double): DoubleArray {
            val u = r * cos(a); val v = r * sin(a)
            return when (axis) { 'x' -> p(cx + h, cy + u, cz + v); 'z' -> p(cx + u, cy + v, cz + h); else -> p(cx + u, cy + h, cz + v) }
        }
        for (i in 0 until profile.size - 1) for (s in 0 until sides) {
            val a0 = 2 * PI * s / sides; val a1 = 2 * PI * (s + 1) / sides
            val (r0, h0) = profile[i]; val (r1, h1) = profile[i + 1]
            t.quad(at(r0, h0, a0), at(r1, h1, a0), at(r1, h1, a1), at(r0, h0, a1))
        }
        return t.mesh(rgb)
    }

    /** Convex polygon (x, z points) extruded from [y0] to [y1]. */
    fun prism(pts: List<Pair<Double, Double>>, y0: Double, y1: Double, rgb: Int): Mesh {
        val t = Tri()
        val n = pts.size
        for (i in 0 until n) {
            val a = pts[i]; val b = pts[(i + 1) % n]
            t.quad(p(a.first, y0, a.second), p(a.first, y1, a.second), p(b.first, y1, b.second), p(b.first, y0, b.second))
        }
        val cx = pts.sumOf { it.first } / n; val cz = pts.sumOf { it.second } / n
        for (i in 0 until n) {
            val a = pts[i]; val b = pts[(i + 1) % n]
            t.tri(p(cx, y1, cz), p(b.first, y1, b.second), p(a.first, y1, a.second))
        }
        return t.mesh(rgb)
    }

    private fun arc(cx: Double, cz: Double, r: Double, from: Double, to: Double, n: Int = 10) =
        (0..n).map { val a = from + (to - from) * it / n; (cx + r * cos(a)) to (cz + r * sin(a)) }

    /** Rounded-end ("stadium") prism, long axis along X. */
    private fun stadium(cx: Double, cz: Double, len: Double, wid: Double, y0: Double, y1: Double, rgb: Int): Mesh {
        val r = wid / 2; val h = max(len / 2 - r, 0.0)
        return prism(arc(cx + h, cz, r, -PI / 2, PI / 2) + arc(cx - h, cz, r, PI / 2, 3 * PI / 2), y0, y1, rgb)
    }

    // ---- 5x7 raised lettering -------------------------------------------------------------------------------------
    internal val FONT: Map<Char, String> = mapOf(
        '0' to ".###.#...##..###.#.###..##...#.###.",
        '1' to "..#...##....#....#....#....#...###.",
        '2' to ".###.#...#....#...#...#...#...#####",
        '3' to "####.....#....#.###.....#....#####.",
        '4' to "...#...##..#.#.#..#.#####...#....#.",
        '5' to "######....####.....#....##...#.###.",
        '6' to ".###.#....#....####.#...##...#.###.",
        '7' to "#####....#...#...#...#....#....#...",
        '8' to ".###.#...##...#.###.#...##...#.###.",
        '9' to ".###.#...##...#.####....#....#.###.",
        'A' to ".###.#...##...#######...##...##...#",
        'B' to "####.#...##...#####.#...##...#####.",
        'C' to ".###.#...##....#....#....#...#.###.",
        'D' to "####.#...##...##...##...##...#####.",
        'E' to "######....#....####.#....#....#####",
        'F' to "######....#....####.#....#....#....",
        'G' to ".###.#...##....#.####...##...#.###.",
        'H' to "#...##...##...#######...##...##...#",
        'I' to ".###...#....#....#....#....#...###.",
        'J' to "..###...#....#....#....#.#..#..##..",
        'K' to "#...##..#.#.#..##...#.#..#..#.#...#",
        'L' to "#....#....#....#....#....#....#####",
        'M' to "#...###.###.#.##.#.##...##...##...#",
        'N' to "#...###..##.#.##..###...##...##...#",
        'O' to ".###.#...##...##...##...##...#.###.",
        'P' to "####.#...##...#####.#....#....#....",
        'Q' to ".###.#...##...##...##.#.##..#..##.#",
        'R' to "####.#...##...#####.#.#..#..#.#...#",
        'S' to ".#####....#.....###.....#....#####.",
        'T' to "#####..#....#....#....#....#....#..",
        'U' to "#...##...##...##...##...##...#.###.",
        'V' to "#...##...##...##...##...#.#.#...#..",
        'W' to "#...##...##...##.#.##.#.###.###...#",
        'X' to "#...##...#.#.#...#...#.#.#...##...#",
        'Y' to "#...##...#.#.#...#....#....#....#..",
        'Z' to "#####....#...#...#...#...#....#####",
        '-' to "...............#####...............",
        '.' to "..........................##...##..",
        '/' to "....#....#...#...#...#...#....#....",
        '+' to ".......#....#..#####..#....#.......",
    )

    /** Raised text lying on a top face at height [y], centred at (cx, cz), reading along +X. */
    fun text(s: String, cx: Double, cz: Double, y: Double, charH: Double, rgb: Int, maxWidth: Double): Mesh? {
        val chars = s.uppercase().filter { it == ' ' || FONT.containsKey(it) }
        if (chars.isEmpty()) return null
        val px = min(charH / 7, maxWidth / (chars.length * 6.0))
        val total = chars.length * 6 * px - px
        val t = Tri()
        var x0 = cx - total / 2
        for (ch in chars) {
            val g = FONT[ch]
            if (g != null && g.length == 35) for (row in 0 until 7) {
                var col = 0
                while (col < 5) {
                    if (g[row * 5 + col] == '#') {
                        var end = col
                        while (end + 1 < 5 && g[row * 5 + end + 1] == '#') end++
                        val xa = x0 + col * px; val xb = x0 + (end + 1) * px
                        val za = cz - 3.5 * px + row * px; val zb = za + px
                        val top = y + 0.03
                        t.quad(p(xa, top, za), p(xa, top, zb), p(xb, top, zb), p(xb, top, za))
                        t.quad(p(xa, y, za), p(xb, y, za), p(xb, top, za), p(xa, top, za))
                        t.quad(p(xa, y, zb), p(xa, top, zb), p(xb, top, zb), p(xb, y, zb))
                        col = end + 1
                    } else col++
                }
            }
            x0 += 6 * px
        }
        return if (t.out.isEmpty()) null else t.mesh(rgb)
    }

    // ---- leads --------------------------------------------------------------------------------------------------------
    /** Through-hole leg: vertical wire from below the board up to [top]. */
    private fun leg(x: Double, z: Double, top: Double, t: Double = 0.5, rgb: Int = METAL) =
        box(x - t / 2, LEG_DEPTH, z - t / 2, x + t / 2, top, z + t / 2, rgb)

    /** Wire that runs along an axis from (x0,z0) to (x1,z1) at height y. */
    private fun run(x0: Double, z0: Double, x1: Double, z1: Double, y: Double, t: Double = 0.45, rgb: Int = METAL) =
        box(min(x0, x1) - t / 2, y - t / 2, min(z0, z1) - t / 2, max(x0, x1) + t / 2, y + t / 2, max(z0, z1) + t / 2, rgb)

    /** Gull-wing SMD lead from the body edge, bent down onto the pad. */
    private fun gullWing(pad: FootprintPad, bodyHalfX: Double, bodyHalfZ: Double, h: Double): List<Mesh> {
        val x = pad.offset.x; val z = pad.offset.y
        val alongZ = abs(z) >= abs(x) && abs(z) > bodyHalfZ * 0.6
        val tw = min(pad.diameter * 0.55, 0.5)
        val y = min(h * 0.45, 0.6) + 0.1
        return if (alongZ) {
            val s = if (z > 0) 1.0 else -1.0
            val edge = s * bodyHalfZ
            val foot = z + s * pad.diameter * 0.25
            listOf(
                box(x - tw / 2, y - 0.1, min(edge, foot), x + tw / 2, y + 0.1, max(edge, foot), METAL),
                box(x - tw / 2, 0.0, foot - 0.1, x + tw / 2, y + 0.1, foot + 0.1, METAL),
                box(x - tw / 2, 0.0, min(z, foot + s * 0.3), x + tw / 2, 0.1, max(z, foot + s * 0.3) + 0.0, METAL),
            )
        } else {
            val s = if (x > 0) 1.0 else -1.0
            val edge = s * bodyHalfX
            val foot = x + s * pad.diameter * 0.25
            listOf(
                box(min(edge, foot), y - 0.1, z - tw / 2, max(edge, foot), y + 0.1, z + tw / 2, METAL),
                box(foot - 0.1, 0.0, z - tw / 2, foot + 0.1, y + 0.1, z + tw / 2, METAL),
            )
        }
    }

    // ---- families ---------------------------------------------------------------------------------------------------
    private fun partTitle(c: Component) = c.name.substringBefore(" (").trim()

    private fun ic(c: Component, f: Footprint, thru: Boolean): List<Mesh> {
        val w = f.bodyWidth; val d = f.bodyDepth; val h = f.bodyHeight
        val y0 = if (thru) 0.5 else 0.1
        val out = ArrayList<Mesh>()
        out += taperBox(0.0, 0.0, y0, y0 + h, w, d, min(0.22, d / 12), 0x1C1C1E)
        // Pin 1 dimple at the corner next to pad 1 and the manufacturer text.
        val first = f.pads.firstOrNull()
        val sx = if (first != null && first.offset.x < 0) -1.0 else 1.0
        val sz = if (first != null && first.offset.y > 0) 1.0 else -1.0
        val top = y0 + h
        out += lathe(listOf(0.0 to 0.0, 0.45 to 0.0, 0.45 to 0.03, 0.0 to 0.03), 0x35363A, 'y', sx * (w / 2 - 0.9), top, sz * (d / 2 - 0.9), 14)
        text(partTitle(c).take(10), 0.0, 0.0, top, min(1.1, d * 0.26), 0xC8CAD0, w - 1.8)?.let { out += it }
        if (thru) {
            val ys = y0 + h * 0.45
            for (pad in f.pads) {
                val s = if (pad.offset.y > 0) 1.0 else -1.0
                val edge = s * d / 2
                out += run(pad.offset.x, edge, pad.offset.x, pad.offset.y, ys, 0.5)
                out += leg(pad.offset.x, pad.offset.y, ys, 0.5)
            }
        } else for (pad in f.pads) out += gullWing(pad, w / 2, d / 2, h)
        return out
    }

    private fun axial(c: Component, f: Footprint, resistor: Boolean): List<Mesh> {
        val a = f.pads[0].offset; val b = f.pads[1].offset
        val half = abs(b.x - a.x) / 2
        val r = f.bodyDepth / 2
        val len = min(f.bodyWidth, half * 2 - 1.0)
        val cy = r + 0.7
        val out = ArrayList<Mesh>()
        val body = if (resistor) 0xD9C9A0 else 0x222226
        out += lathe(listOf(0.0 to -len / 2, r * 0.7 to -len / 2, r * 0.97 to -len / 2 + 0.35, r to -len / 2 + 0.9, r to len / 2 - 0.9,
            r * 0.97 to len / 2 - 0.35, r * 0.7 to len / 2, 0.0 to len / 2), body, 'x', 0.0, cy, 0.0)
        if (resistor) {
            val colours = ResistorCode.ohms(c.value)?.let { ResistorCode.bands(it) }
            colours?.forEachIndexed { i, rgb ->
                val pos = -len / 2 + len * (0.2 + 0.14 * i + if (i == 3) 0.1 else 0.0)
                out += lathe(listOf(r * 1.02 to pos - 0.2, r * 1.02 to pos + 0.2), rgb, 'x', 0.0, cy, 0.0, 20)
                    .let { m -> m }
            }
        } else {
            out += lathe(listOf(r * 1.03 to len / 2 - 1.9, r * 1.03 to len / 2 - 1.2), 0xDADADA, 'x', 0.0, cy, 0.0, 20)
        }
        for (pad in listOf(a, b)) {
            val s = if (pad.x < 0) -1.0 else 1.0
            out += leg(pad.x, pad.y, cy)
            out += run(pad.x, pad.y, s * len / 2, pad.y, cy)
        }
        return out
    }

    private fun chip(c: Component, f: Footprint): List<Mesh> {
        val w = f.bodyWidth; val d = f.bodyDepth; val h = f.bodyHeight
        val diode = c.category == Category.DIODE
        val cap = (w * 0.22).coerceIn(0.2, 1.3)
        val out = ArrayList<Mesh>()
        val body = when {
            diode -> 0x1E1E22
            c.category == Category.CAPACITOR -> if (f.name.startsWith("Tantalum")) 0xE0A21B else 0xA9845A
            else -> 0x1A1A1A
        }
        out += bevelBox(0.0, 0.0, 0.05, 0.05 + h, w, d, 0.08, body)
        val ends = if (diode) listOf(1.0) else listOf(-1.0, 1.0)
        for (s in ends) out += box(s * (w / 2 - cap / 2) - cap / 2, 0.02, -d / 2 - 0.02, s * (w / 2 - cap / 2) + cap / 2, 0.08 + h, d / 2 + 0.02, METAL)
        if (c.category == Category.RESISTOR && w >= 1.9) {
            ResistorCode.ohms(c.value)?.let { text(ResistorCode.smd(it), 0.0, 0.0, 0.05 + h, min(d * 0.5, 0.9), 0xE8E8E8, w - 2 * cap - 0.2)?.let(out::add) }
        }
        return out
    }

    private fun electrolytic(c: Component, f: Footprint): List<Mesh> {
        val r = f.bodyWidth / 2; val h = f.bodyHeight
        val out = ArrayList<Mesh>()
        out += lathe(listOf(0.0 to 0.1, r * 0.93 to 0.1, r * 0.93 to 0.8, r to 0.8, r to h - 0.9, r * 0.95 to h - 0.45, r * 0.9 to h - 0.2, 0.0 to h - 0.2),
            if (c.model3d.rgb == 0) 0x1F3A93 else c.model3d.rgb, 'y', 0.0, 0.0, 0.0, 32)
        out += lathe(listOf(0.0 to h - 0.2, r * 0.88 to h - 0.2, r * 0.88 to h - 0.12, 0.0 to h - 0.12), 0xC4C7CC, 'y', 0.0, 0.0, 0.0, 32)
        // Vent groove (K cross) and polarity stripe on the negative side (pad 2).
        out += box(-r * 0.55, h - 0.13, -0.09, r * 0.55, h - 0.1, 0.09, 0x8E9197)
        out += box(-0.09, h - 0.13, -r * 0.55, 0.09, h - 0.1, r * 0.55, 0x8E9197)
        val neg = f.pads.getOrNull(1)?.offset?.x ?: r
        val s = if (neg >= 0) 1.0 else -1.0
        out += box(s * r * 0.9 - (if (s > 0) 0.0 else 0.18), 1.2, -r * 0.42, s * r * 0.9 + (if (s > 0) 0.18 else 0.0), h - 1.4, r * 0.42, 0xE6E8EC)
        for (pad in f.pads) out += leg(pad.offset.x, pad.offset.y, 0.2)
        return out
    }

    private fun led(c: Component, f: Footprint): List<Mesh> {
        val r = f.bodyWidth / 2; val h = f.bodyHeight
        val rgb = if (c.model3d.rgb == 0) 0xE53935 else c.model3d.rgb
        val dome = r
        val out = ArrayList<Mesh>()
        val prof = ArrayList<Pair<Double, Double>>()
        prof += 0.0 to 0.9; prof += (r + 0.45) to 0.9; prof += (r + 0.45) to 1.5; prof += r to 1.5; prof += r to h - dome
        for (i in 1..8) { val a = PI / 2 * i / 8; prof += (r * cos(a)) to (h - dome + dome * sin(a)) }
        out += lathe(prof, rgb, 'y', 0.0, 0.0, 0.0, 32)
        for ((i, pad) in f.pads.withIndex()) {
            out += leg(pad.offset.x, pad.offset.y, 0.95, 0.5)
            if (i < 2) out += box(pad.offset.x - 0.15, 1.5, -0.6, pad.offset.x + 0.15, 1.5 + (h - dome) * 0.55, 0.6, METAL)
        }
        return out
    }

    private fun to92(f: Footprint): List<Mesh> {
        val w = f.bodyWidth; val d = f.bodyDepth; val h = f.bodyHeight
        val pts = arc(0.0, 0.0, w / 2, PI, 2 * PI, 12).map { it.first to it.second * (d / 2) / (w / 2) } // round back (-z)
        val body = prism(pts, 1.0, 1.0 + h, 0x1E1E20)
        val out = arrayListOf(body)
        for (pad in f.pads) out += leg(pad.offset.x, pad.offset.y, 1.2, 0.5)
        return out
    }

    private fun to220(f: Footprint): List<Mesh> {
        val w = f.bodyWidth; val d = f.bodyDepth; val h = f.bodyHeight
        val pl = h * 0.62
        val out = ArrayList<Mesh>()
        out += bevelBox(0.0, 0.0, 3.0, 3.0 + pl, w, d, 0.3, 0x1C1C1E)
        out += box(-w / 2 + 0.2, 3.0 + pl, -d / 2 + 0.2, w / 2 - 0.2, h - 0.2 + 3.0 - 3.0, -d / 2 + 0.2 + 1.2, 0xBFC2C8)
        out += lathe(listOf(1.7 to -d / 2 + 0.1, 1.7 to -d / 2 + 1.5), 0x141416, 'z', 0.0, h - 3.2, 0.0, 20)
        for (pad in f.pads) {
            out += leg(pad.offset.x, pad.offset.y, 3.2, 0.7)
        }
        return out
    }

    private fun connector(c: Component, f: Footprint): List<Mesh> {
        val xs = f.pads.map { it.offset.x }; val zs = f.pads.map { it.offset.y }
        val pad = f.pads.maxOfOrNull { it.diameter } ?: 1.6
        val x0 = xs.min() - 1.27; val x1 = xs.max() + 1.27
        val z0 = zs.min() - 1.27; val z1 = zs.max() + 1.27
        val bh = min(max(f.bodyHeight, 2.0), 12.0)
        val out = ArrayList<Mesh>()
        val rgb = if (c.model3d.rgb == 0) 0x202022 else c.model3d.rgb
        out += bevelBox((x0 + x1) / 2, (z0 + z1) / 2, 0.1, 0.1 + min(bh, 2.5 + (z1 - z0) * 0.2).let { if (c.refPrefix == "J" && f.name.startsWith("Header")) 2.5 else bh }, x1 - x0, z1 - z0, 0.2, rgb)
        val pin = min(0.64, pad * 0.45)
        for (p in f.pads) out += box(p.offset.x - pin / 2, LEG_DEPTH, p.offset.y - pin / 2, p.offset.x + pin / 2, 8.6, p.offset.y + pin / 2, GOLD)
        return out
    }

    private fun crystal(f: Footprint): List<Mesh> {
        val h = f.bodyHeight
        val out = ArrayList<Mesh>()
        if (f.bodyWidth == f.bodyDepth) {
            out += lathe(listOf(0.0 to 0.2, f.bodyWidth / 2 to 0.2, f.bodyWidth / 2 to h - 0.5, f.bodyWidth * 0.42 to h, 0.0 to h), 0xD3D5DA, 'y', 0.0, 0.0, 0.0, 24)
        } else {
            out += stadium(0.0, 0.0, f.bodyWidth, f.bodyDepth, 0.3, 0.3 + h, 0xD3D5DA)
            out += stadium(0.0, 0.0, f.bodyWidth * 0.8, f.bodyDepth * 0.8, 0.3 + h, 0.34 + h, 0xB4B7BD)
        }
        for (p in f.pads) out += leg(p.offset.x, p.offset.y, 0.5, 0.45)
        return out
    }

    private fun disc(c: Component, f: Footprint): List<Mesh> {
        val r = f.bodyWidth / 2; val t = max(f.bodyDepth, 1.5)
        val cy = r + 1.6
        val rgb = if (c.model3d.rgb == 0) 0xC07A2B else c.model3d.rgb
        val out = arrayListOf(lathe(listOf(0.0 to -t / 2, r * 0.96 to -t / 2, r to -t * 0.25, r to t * 0.25, r * 0.96 to t / 2, 0.0 to t / 2), rgb, 'z', 0.0, cy, 0.0, 30))
        for (p in f.pads) { out += leg(p.offset.x, p.offset.y, cy - r * 0.5, 0.5) }
        return out
    }


    private fun tact(c: Component, f: Footprint): List<Mesh> {
        val w = f.bodyWidth; val d = f.bodyDepth; val h = f.bodyHeight
        val out = ArrayList<Mesh>()
        out += bevelBox(0.0, 0.0, 0.1, 0.1 + h * 0.55, w, d, 0.2, 0x26262A)
        out += bevelBox(0.0, 0.0, 0.1 + h * 0.55, 0.1 + h * 0.7, w * 0.92, d * 0.92, 0.15, 0xC9CCD1)
        val r = min(w, d) * 0.26
        out += lathe(listOf(0.0 to 0.1 + h * 0.7, r to 0.1 + h * 0.7, r to h + 0.1, r * 0.85 to h + 0.35, 0.0 to h + 0.35), 0x1F1F22, 'y', 0.0, 0.0, 0.0, 24)
        for (p in f.pads) out += leg(p.offset.x, p.offset.y, 0.3, 0.6)
        return out
    }

    private fun lcd(c: Component, f: Footprint): List<Mesh> {
        val w = f.bodyWidth; val d = f.bodyDepth
        val out = ArrayList<Mesh>()
        val top = 0.1 + min(f.bodyHeight, 9.0)
        out += box(-w / 2, top - 1.6, -d / 2, w / 2, top, d / 2, 0x0F6B3A)
        out += box(-w / 2 + 2, top, -d / 2 + 4, w / 2 - 2, top + 5.5, d / 2 - 2, 0xB7BBC1)
        out += box(-w / 2 + 6, top + 5.5, -d / 2 + 8, w / 2 - 6, top + 5.6, d / 2 - 5, 0x2F7D7A)
        for (pad in f.pads) out += box(pad.offset.x - 0.3, LEG_DEPTH, pad.offset.y - 0.3, pad.offset.x + 0.3, top, pad.offset.y + 0.3, GOLD)
        return out
    }

    private fun terminal(c: Component, f: Footprint): List<Mesh> {
        val xs = f.pads.map { it.offset.x }; val zs = f.pads.map { it.offset.y }
        val pitch = if (xs.size > 1) abs(xs[1] - xs[0]) else 5.08
        val x0 = xs.min() - pitch / 2; val x1 = xs.max() + pitch / 2
        val z0 = zs.min() - 4.0; val z1 = zs.max() + 4.0
        val out = ArrayList<Mesh>()
        out += bevelBox((x0 + x1) / 2, (z0 + z1) / 2, 0.1, 10.0, x1 - x0, z1 - z0, 0.3, 0x1E8E3E)
        for (p in f.pads) {
            out += lathe(listOf(0.0 to 10.0, 1.9 to 10.0, 1.9 to 10.3, 0.0 to 10.3), 0xBFC3C8, 'y', p.offset.x, 0.0, p.offset.y, 18)
            out += box(p.offset.x - 1.5, 10.3, p.offset.y - 0.2, p.offset.x + 1.5, 10.35, p.offset.y + 0.2, 0x2B2B2E)
            out += leg(p.offset.x, p.offset.y, 0.4, 0.9)
        }
        return out
    }

    private fun module(c: Component, f: Footprint): List<Mesh> {
        val out = ArrayList<Mesh>()
        val raise = 8.5
        val rgb = if (c.model3d.rgb == 0) 0x1565C0 else c.model3d.rgb
        out += box(-f.bodyWidth / 2, raise, -f.bodyDepth / 2, f.bodyWidth / 2, raise + 1.6, f.bodyDepth / 2, rgb)
        val rows = f.pads.map { it.offset.y }.distinct()
        for (z in rows) {
            val xs = f.pads.filter { it.offset.y == z }.map { it.offset.x }
            out += box(xs.min() - 1.27, 0.1, z - 1.27, xs.max() + 1.27, raise, z + 1.27, 0x1C1C1E)
        }
        out += box(-f.bodyWidth * 0.18, raise + 1.6, -f.bodyDepth * 0.2, f.bodyWidth * 0.18, raise + 4.0, f.bodyDepth * 0.2, 0xB9BDC4)
        text(partTitle(c).removePrefix("Module").take(12), 0.0, f.bodyDepth * 0.33, raise + 1.6, 1.4, 0xF2F2F2, f.bodyWidth * 0.8)?.let(out::add)
        for (p in f.pads) out += box(p.offset.x - 0.32, LEG_DEPTH, p.offset.y - 0.32, p.offset.x + 0.32, 0.2, p.offset.y + 0.32, GOLD)
        return out
    }

    private fun generic(c: Component, f: Footprint): List<Mesh> {
        val thru = f.pads.any { it.drill > 0 }
        val rgb = if (c.model3d.rgb == 0) 0x303033 else c.model3d.rgb
        val out = ArrayList<Mesh>()
        val y0 = if (thru) 0.4 else 0.1
        if (f.bodyWidth <= 0 || f.bodyDepth <= 0) return out
        if (c.model3d.shape == BodyShape.CYLINDER) {
            val r = f.bodyWidth / 2
            out += lathe(listOf(0.0 to y0, r to y0, r to y0 + f.bodyHeight * 0.9, r * 0.92 to y0 + f.bodyHeight, 0.0 to y0 + f.bodyHeight), rgb, 'y', 0.0, 0.0, 0.0, 28)
            if (r > 4.0) out += MeshFactory.cylinder(0.0, y0 + f.bodyHeight, 0.0, r * 0.12, 0.03, 0x050505, 14)
        } else out += bevelBox(0.0, 0.0, y0, y0 + f.bodyHeight, f.bodyWidth, f.bodyDepth, min(0.4, f.bodyHeight / 4), rgb)
        for (p in f.pads) {
            if (p.drill > 0) out += leg(p.offset.x, p.offset.y, y0 + 0.2, 0.55)
            else { val s = p.diameter * 0.6; out += box(p.offset.x - s / 2, 0.0, p.offset.y - s / 2, p.offset.x + s / 2, 0.2, p.offset.y + s / 2, METAL) }
        }
        return out
    }

    /** Models for a library part. Imported meshes win over the procedural body. */
    fun build(c: Component): List<Mesh> {
        c.model3d.meshes?.let { return it }
        val f = c.footprint
        if (f.pads.isEmpty()) return emptyList()
        val n = f.name
        val thru = f.pads.all { it.drill > 0 }
        return when {
            n == "Axial-10.16" -> axial(c, f, true)
            n == "DO-41" || n == "DO-35" -> axial(c, f, false)
            n in setOf("0402", "0603", "0805", "1206", "SOD-123", "SMA") || n.startsWith("Tantalum") -> chip(c, f)
            n.startsWith("Radial-") -> electrolytic(c, f)
            n.startsWith("LED-") -> led(c, f)
            n.startsWith("TO-92") -> to92(f)
            n.startsWith("TO-220") -> to220(f)
            n.startsWith("DIP-") -> ic(c, f, true)
            n.startsWith("SOIC-") || n.startsWith("SOT") || n.startsWith("LQFP") -> ic(c, f, false)
            n.startsWith("HC-49") || n.startsWith("Cylinder") -> crystal(f)
            n.startsWith("Disc-") || n.startsWith("Film-") -> disc(c, f)
            n.startsWith("Tact") -> tact(c, f)
            n.startsWith("LCD") -> lcd(c, f)
            n.startsWith("Terminal") -> terminal(c, f)
            n.startsWith("Module-") -> module(c, f)
            n.startsWith("Header") || n.startsWith("Socket") || n.startsWith("JST") || n.startsWith("Terminal") ||
                n.startsWith("Servo") || n.startsWith("Stepper") || c.category == Category.CONNECTOR -> connector(c, f)
            c.category == Category.IC && thru -> ic(c, f, true)
            else -> generic(c, f)
        }
    }
}
