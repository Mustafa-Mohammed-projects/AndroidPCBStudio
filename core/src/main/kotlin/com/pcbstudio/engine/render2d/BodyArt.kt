package com.pcbstudio.engine.render2d

import com.pcbstudio.domain.graphics.*
import com.pcbstudio.domain.model.BodyShape
import com.pcbstudio.domain.model.Category
import com.pcbstudio.domain.model.Component
import kotlin.math.max
import kotlin.math.min

/** Top-down drawings of real component bodies, in footprint coordinates (origin at the footprint centre). */
internal object BodyArt {
    private val chipNames = setOf("0402", "0603", "0805", "1206")
    private fun c(rgb: Int, a: Int = 255) = argb(rgb, a)
    private val metal = c(0xC9CDD2)
    private val metalDark = c(0x8E949B)
    private val black = c(0x1B1B1D)
    private val label = c(0xE6E6E6, 215)

    private fun fit(text: String, widthMm: Double, maxSize: Double) =
        min(maxSize, widthMm / (max(1, text.length) * 0.62))

    /** True for footprints whose pads sit at the two ends and are shown by a bracket-only silkscreen. */
    fun isChip(fpName: String) = fpName in chipNames || fpName == "SOD-123" || fpName == "SMA"

    /** Draws [comp]'s body into [s]. */
    fun draw(comp: Component, s: ShapeList) {
        val fp = comp.footprint
        val w = fp.bodyWidth; val d = fp.bodyDepth
        val name = fp.name
        val value = comp.value
        when {
            name in chipNames -> chip(comp, s, w, d)
            name == "SOD-123" || name == "SMA" -> smdDiode(s, w, d)
            name == "Tantalum-A" -> { terminals(s, w, d); s.box(0.0, 0.0, w * 0.82, d, c(0xE0A526), c(0x9C6F10), 0.1, 0.2)
                s.rect(-w * 0.41, -d / 2, w * 0.14, d, c(0x5A3B08)) }
            name == "SMD-L-4x4" -> { s.box(0.0, 0.0, w, d, c(0x3A3A3F), c(0x222226), 0.1, 0.4); s.box(0.0, 0.0, w * 0.8, d * 0.8, c(0x55555C), null, 0.0, 0.3)
                s.text(value.replace("uH", ""), 0.0, 0.0, 1.1, label) }
            name == "Axial-10.16" -> axialResistor(s, value, w, d, fp.pads[1].offset.x)
            name == "DO-35" || name == "DO-41" -> axialDiode(s, name == "DO-35", w, d, fp.pads[1].offset.x)
            name.startsWith("LED-") -> led(comp, s, w / 2)
            name.startsWith("Radial-") -> electrolytic(comp, s, w / 2)
            name == "Film-P5" -> { s.box(0.0, 0.0, w, d + 3.0, c(comp.model3d.rgb), darken(comp.model3d.rgb), 0.15, 0.5); s.text(value, 0.0, 0.0, fit(value, w, 1.3), label) }
            name == "L-Radial-P5" || name == "Toroid-P10" -> toroid(s, w / 2, name == "Toroid-P10")
            name == "Disc-P5" -> s.circle(0.0, 0.0, w / 2, c(0xC0702A), c(0x8A4A14), 0.15)
            name == "TO-92" -> to92(comp, s, w, d)
            name.startsWith("TO-220") -> to220(comp, s, w, d)
            name == "SOT-23" -> { s.box(0.0, 0.0, w, d, black, c(0x333333), 0.05, 0.2); for (p in fp.pads) leg(s, p.offset.x, p.offset.y, 0.0, 0.0, 0.25) }
            name == "SOT-223" -> { s.box(0.0, 0.0, w, d, black, c(0x333333), 0.05, 0.3); s.box(0.0, -2.8, 3.0, 2.1, metal, metalDark, 0.08)
                s.text(value, 0.0, 0.0, fit(value, w * 0.9, 1.0), label) }
            name.startsWith("DIP-") || name.startsWith("SOIC-") || name.startsWith("LQFP") -> ic(comp, s, w, d, name.startsWith("SOIC"))
            name.startsWith("Header-") || name.startsWith("Socket-") -> header(comp, s, w, d, name.startsWith("Socket"))
            name.startsWith("JST") -> { s.box(0.0, 0.0, w, d, c(0xF2EBD0), c(0xC9BE96), 0.12, 0.4); fp.pads.forEach { s.box(it.offset.x, it.offset.y, 0.7, 0.7, c(0xD6AE52), null, 0.0) } }
            name.startsWith("Terminal") -> terminal(comp, s, w, d)
            name == "DC-Jack" || name.startsWith("USB") || name.startsWith("HDMI") -> { s.box(0.0, 0.0, w, d, metal, metalDark, 0.15, 0.4); s.box(0.0, 0.0, w * 0.75, d * 0.5, c(0x2A2A2E), null, 0.0, 0.3) }
            name == "HC-49S" -> { s.box(0.0, 0.0, w, d, c(0xD5D9DD), c(0x8E949B), 0.15, d / 2); s.text(value, 0.0, 0.0, fit(value, w * 0.8, 1.6), c(0x222222)) }
            name == "Cylinder-3x8" || name.startsWith("Holder-CR") -> { s.circle(0.0, 0.0, w / 2, c(0xD5D9DD), c(0x8E949B), 0.15); s.circle(-w * 0.12, -w * 0.12, w * 0.2, c(0xFFFFFF, 90), null, 0.0) }
            name == "Relay-placeholder" -> { s.box(0.0, 0.0, w, d, c(0x2A66B8), c(0x1B4580), 0.2, 0.5); s.text("RELAY", 0.0, 0.0, 2.2, label, bold = true) }
            name == "Transformer-placeholder" -> { s.box(0.0, 0.0, w, d, c(0x4E3B31), c(0x2D2019), 0.2, 0.8); s.text("TRAFO", 0.0, 0.0, 2.6, label, bold = true) }
            name.startsWith("LCD") -> lcd(s, w, d)
            name.startsWith("OLED") -> { s.box(0.0, 0.0, w, d, c(0x153E6B), c(0x0C2742), 0.2, 0.8); s.box(0.0, 1.0, w * 0.8, d * 0.62, black, c(0x333333), 0.1, 0.3) }
            name.startsWith("7SEG") -> { s.box(0.0, 0.0, w, d, c(0x2A0D0D), c(0x120505), 0.2, 0.5); s.text("8.", 0.0, 0.0, d * 0.7, c(0xFF3B30), bold = true) }
            name.startsWith("Tact") || name.startsWith("Push-") -> { s.box(0.0, 0.0, w, d, c(0x4A4D52), c(0x2A2C30), 0.15, 0.6); s.circle(0.0, 0.0, min(w, d) * 0.36, c(0x23252A), c(0x111214), 0.15)
                s.circle(-0.3, -0.3, min(w, d) * 0.12, c(0xFFFFFF, 60), null, 0.0) }
            name.startsWith("Toggle") || name.startsWith("Slide") -> { s.box(0.0, 0.0, w, d, metal, metalDark, 0.15, 0.6); s.box(0.0, 0.0, w * 0.35, d * 0.55, c(0x2B2B2E), null, 0.0, 0.4) }
            name.startsWith("Fuse") -> { s.box(0.0, 0.0, w, d, c(0xF3E6C6, 170), c(0xB7A67E), 0.12, 0.6); s.rect(-w / 2, -d / 2, 3.0, d, metal, metalDark, 0.1); s.rect(w / 2 - 3.0, -d / 2, 3.0, d, metal, metalDark, 0.1)
                s.line(-w / 2 + 3.0, 0.0, w / 2 - 3.0, 0.0, 0.15, c(0x555555)) }
            name.startsWith("Buzzer") -> { s.circle(0.0, 0.0, w / 2, c(0x15151A), c(0x000000), 0.2); s.circle(0.0, 0.0, w * 0.36, null, c(0x34343C), 0.12); s.circle(0.0, 0.0, 0.9, c(0x050507), null, 0.0) }
            name.startsWith("Speaker") -> { s.circle(0.0, 0.0, w / 2, c(0x24262B), c(0x0E0F11), 0.3); s.circle(0.0, 0.0, w * 0.36, null, c(0x3A3D44), 0.3); s.circle(0.0, 0.0, w * 0.14, c(0x0E0F11), null, 0.0) }
            name.startsWith("Motor-") -> { s.circle(0.0, 0.0, w / 2, c(0xC4C8CD), c(0x8E949B), 0.2); s.circle(0.0, 0.0, w * 0.18, c(0x50555B), null, 0.0); s.text("M", 0.0, 0.0, w * 0.3, c(0x333333), bold = true) }
            name.startsWith("Fan") -> { s.box(0.0, 0.0, w, d, c(0x1E242B), c(0x0E1216), 0.2, 3.0); s.circle(0.0, 0.0, w * 0.4, c(0x2C333B), c(0x0E1216), 0.2); s.circle(0.0, 0.0, w * 0.12, c(0x0E1216), null, 0.0) }
            name.startsWith("Servo") -> { s.box(0.0, 0.0, w, d, c(0x2A78B8), c(0x1B4F7D), 0.2, 0.6); s.circle(w * 0.25, 0.0, d * 0.28, c(0xF0F0F0), c(0xBBBBBB), 0.15); s.text("SG90", -w * 0.2, 0.0, 2.2, label, bold = true) }
            name.startsWith("Snap-9V") || name.startsWith("Holder-") || name.startsWith("Stepper") -> { s.box(0.0, 0.0, w, d, c(comp.model3d.rgb), darken(comp.model3d.rgb), 0.2, 0.8); s.text(value, 0.0, 0.0, fit(value, w * 0.8, 3.0), label, bold = true) }
            name.startsWith("Sensor-") || name.startsWith("PIR") || name.startsWith("TM1637") || name.startsWith("Module-") || name.startsWith("Trimmer") || name.startsWith("Pot-") ->
                module(comp, s, w, d)
            else -> { s.box(0.0, 0.0, w, d, c(comp.model3d.rgb), darken(comp.model3d.rgb), 0.15, 0.4); s.text(value, 0.0, 0.0, fit(value, w * 0.85, 1.6), label) }
        }
    }

    private fun darken(rgb: Int, f: Double = 0.65): Int {
        val r = ((rgb shr 16 and 255) * f).toInt(); val g = ((rgb shr 8 and 255) * f).toInt(); val b = ((rgb and 255) * f).toInt()
        return argb((r shl 16) or (g shl 8) or b)
    }

    private fun terminals(s: ShapeList, w: Double, d: Double) {
        s.rect(-w / 2 - 0.1, -d / 2, w * 0.2, d, metal, metalDark, 0.08)
        s.rect(w / 2 - w * 0.2 + 0.1, -d / 2, w * 0.2, d, metal, metalDark, 0.08)
    }

    private fun leg(s: ShapeList, x: Double, y: Double, bx: Double, by: Double, wd: Double) = s.line(bx, by, x, y, wd, metal)

    private fun chip(comp: Component, s: ShapeList, w: Double, d: Double) {
        when (comp.category) {
            Category.RESISTOR -> {
                s.box(0.0, 0.0, w, d, c(0x18181A), c(0x2C2C30), 0.05, 0.08)
                terminals(s, w, d)
                val code = ResistorCode.ohms(comp.value)?.let { ResistorCode.smd(it) }
                if (code != null && w >= 1.5) s.text(code, 0.0, 0.0, min(d * 0.62, w * 0.28), label, bold = true)
            }
            Category.DIODE -> {  // SMD LED
                val rgb = comp.model3d.rgb
                s.box(0.0, 0.0, w, d, c(0xE9E9E4), c(0xB8B8B0), 0.05, 0.1)
                s.circle(0.0, 0.0, d * 0.32, c(rgb), darken(rgb), 0.05)
                s.rect(w / 2 - 0.35, -d / 2, 0.35, d, c(0x2E7D32))
            }
            else -> {
                s.box(0.0, 0.0, w, d, c(0xB98B54), c(0x8A6232), 0.05, 0.08)
                terminals(s, w, d)
            }
        }
        s.line(-w / 2 + 0.1, -d / 2 + 0.05, w / 2 - 0.1, -d / 2 + 0.05, 0.05, c(0xFFFFFF, 60))
    }

    private fun smdDiode(s: ShapeList, w: Double, d: Double) {
        s.box(0.0, 0.0, w, d, black, c(0x333333), 0.05, 0.15); terminals(s, w, d)
        s.rect(-w / 2 + w * 0.2, -d / 2, w * 0.12, d, c(0xD0D0D0))
    }

    private fun axialResistor(s: ShapeList, value: String, w: Double, d: Double, legX: Double) {
        s.line(-legX, 0.0, -w / 2, 0.0, 0.55, metal); s.line(legX, 0.0, w / 2, 0.0, 0.55, metal)
        s.poly(roundedRect(-w / 2, -d / 2, w, d, d * 0.45, 4), true, c(0xDCC590), c(0xA58B4E), 0.1)
        val bands = ResistorCode.ohms(value)?.let { ResistorCode.bands(it) } ?: emptyList()
        val xs = listOf(-w * 0.28, -w * 0.15, -w * 0.02, w * 0.30)
        bands.forEachIndexed { i, rgb -> s.rect(xs[i] - 0.22, -d / 2 + 0.02, 0.44, d - 0.04, c(rgb)) }
        s.line(-w / 2 + 0.7, -d / 2 + 0.3, w / 2 - 0.7, -d / 2 + 0.3, 0.2, c(0xFFFFFF, 90))
    }

    private fun axialDiode(s: ShapeList, glass: Boolean, w: Double, d: Double, legX: Double) {
        s.line(-legX, 0.0, -w / 2, 0.0, 0.5, metal); s.line(legX, 0.0, w / 2, 0.0, 0.5, metal)
        s.poly(roundedRect(-w / 2, -d / 2, w, d, d * 0.3, 4), true, if (glass) c(0xE59A52) else c(0x222225), if (glass) c(0x9A5A1E) else c(0x000000), 0.1)
        s.rect(w / 2 - (if (glass) 0.9 else 1.0), -d / 2, if (glass) 0.55 else 0.8, d, if (glass) c(0x111111) else c(0xD8D8D8))
    }

    private fun led(comp: Component, s: ShapeList, r: Double) {
        val rgb = comp.model3d.rgb
        s.circle(0.0, 0.0, r + 0.25, c(darken(rgb, 0.6)), null, 0.0)
        s.circle(0.0, 0.0, r, c(rgb, 235), c(darken(rgb), 255), 0.12)
        s.circle(0.0, 0.0, r * 0.62, null, c(0xFFFFFF, 70), 0.1)
        s.circle(-r * 0.35, -r * 0.4, r * 0.22, c(0xFFFFFF, 140), null, 0.0)
        s.line(r * 0.88, -r * 0.45, r * 0.88, r * 0.45, 0.35, c(0x000000, 90))  // flat = cathode side
    }

    private fun electrolytic(comp: Component, s: ShapeList, r: Double) {
        val rgb = comp.model3d.rgb
        s.circle(0.0, 0.0, r, c(rgb), c(darken(rgb, 0.5)), 0.2)
        s.circle(0.0, 0.0, r * 0.8, c(rgb), c(0xFFFFFF, 50), 0.15)
        s.poly((0..16).map { val a = Math.toRadians(-52.0 + 104.0 * it / 16); com.pcbstudio.domain.model.Point(r * Math.cos(a), r * Math.sin(a)) } +
            listOf(com.pcbstudio.domain.model.Point(r * 0.4, r * 0.62), com.pcbstudio.domain.model.Point(r * 0.4, -r * 0.62)), true, c(0xD0D5DA), null, 0.0)
        s.text("−", r * 0.72, 0.0, r * 0.55, c(0x333333), bold = true)
        s.line(-r * 0.5, -r * 0.5, r * 0.1, r * 0.5, 0.15, c(0x000000, 60)); s.line(-r * 0.5, r * 0.5, r * 0.1, -r * 0.5, 0.15, c(0x000000, 60))
        val v = comp.value
        s.text(v, -r * 0.28, 0.0, min(r * 0.32, 1.3), c(0xFFFFFF, 230), bold = true, rot = 90)
    }

    private fun toroid(s: ShapeList, r: Double, copper: Boolean) {
        if (copper) {
            s.circle(0.0, 0.0, r, c(0xB0652A), c(0x6E3A14), 0.2); s.circle(0.0, 0.0, r * 0.42, c(0x3A3A3F), c(0x1A1A1D), 0.2)
            for (i in 0 until 24) { val a = Math.PI * 2 * i / 24; s.line(Math.cos(a) * r * 0.45, Math.sin(a) * r * 0.45, Math.cos(a) * r * 0.97, Math.sin(a) * r * 0.97, 0.35, c(0xE08A45)) }
        } else {
            s.circle(0.0, 0.0, r, c(0x2E4053), c(0x1A2530), 0.2); s.circle(0.0, 0.0, r * 0.55, null, c(0x4B6076), 0.15)
        }
    }

    private fun to92(comp: Component, s: ShapeList, w: Double, d: Double) {
        val r = w / 2
        val pts = (0..18).map { val a = Math.PI + Math.PI * it / 18; com.pcbstudio.domain.model.Point(r * Math.cos(a), d / 2 + r * Math.sin(a) * 0.98) }
        s.poly(pts, true, black, c(0x000000), 0.1)
        s.arc(0.0, d / 2, r * 0.82, 200.0, 140.0, 0.12, c(0xFFFFFF, 60))
        val v = comp.value
        s.text(v, 0.0, d / 2 - r * 0.55, fit(v, w * 0.8, 1.0), label)
    }

    private fun to220(comp: Component, s: ShapeList, w: Double, d: Double) {
        s.box(0.0, 0.0, w, d, black, c(0x000000), 0.1, 0.2)
        s.rect(-w / 2, -d / 2 - 1.3, w, 1.4, metal, metalDark, 0.12)
        s.circle(0.0, -d / 2 - 0.55, 0.55, c(0x555555), null, 0.0)
        s.text(comp.value, 0.0, 0.2, fit(comp.value, w * 0.85, 1.3), label)
    }

    private fun ic(comp: Component, s: ShapeList, w: Double, d: Double, smd: Boolean) {
        if (smd) for (p in comp.footprint.pads) s.line(p.offset.x, p.offset.y, p.offset.x, p.offset.y * 0.55, 0.45, metal)
        s.poly(roundedRect(-w / 2, -d / 2, w, d, 0.35), true, c(0x1E1E21), c(0x0A0A0B), 0.12)
        s.line(-w / 2 + 0.3, -d / 2 + 0.15, w / 2 - 0.3, -d / 2 + 0.15, 0.15, c(0xFFFFFF, 40))
        val nr = min(1.0, d * 0.17)
        s.arc(-w / 2, 0.0, nr, 270.0, 180.0, 0.18, c(0x6E6E75))
        s.circle(-w / 2 + 1.0, d / 2 - 1.0, min(0.45, d * 0.08), c(0x6E6E75), null, 0.0)
        s.text(comp.value, 0.3, 0.0, fit(comp.value, w * 0.8, 1.7), label, bold = true)
    }

    private fun header(comp: Component, s: ShapeList, w: Double, d: Double, socket: Boolean) {
        s.box(0.0, 0.0, w, d + (if (comp.footprint.pads.map { it.offset.y }.distinct().size > 1) 2.54 else 0.0),
            if (socket) c(0x2A2B2F) else black, c(0x000000), 0.1, 0.1)
        comp.footprint.pads.forEach {
            if (socket) s.box(it.offset.x, it.offset.y, 1.1, 1.1, c(0x050506), null, 0.0)
            else { s.box(it.offset.x, it.offset.y, 1.0, 1.0, c(0xD6AE52), c(0x8E6B1E), 0.06); s.box(it.offset.x - 0.15, it.offset.y - 0.15, 0.4, 0.4, c(0xFFFFFF, 90), null, 0.0) }
        }
    }

    private fun terminal(comp: Component, s: ShapeList, w: Double, d: Double) {
        s.box(0.0, 0.0, w, d, c(0x1F9A55), c(0x146B3A), 0.2, 0.5)
        comp.footprint.pads.forEach {
            s.circle(it.offset.x, it.offset.y - d * 0.12, d * 0.27, c(0xC9CDD2), c(0x8E949B), 0.12)
            s.line(it.offset.x - d * 0.2, it.offset.y - d * 0.12, it.offset.x + d * 0.2, it.offset.y - d * 0.12, 0.3, c(0x555B61))
            s.box(it.offset.x, it.offset.y + d * 0.3, 3.0, d * 0.2, c(0x0B3D22), null, 0.0)
        }
    }

    private fun lcd(s: ShapeList, w: Double, d: Double) {
        s.box(0.0, 0.0, w, d, c(0x176B3A), c(0x0E4526), 0.3, 1.0)
        s.box(0.0, 0.0, w * 0.88, d * 0.72, c(0x2A2D30), c(0x111214), 0.2, 0.5)
        s.box(0.0, 0.0, w * 0.8, d * 0.5, c(0x8FB28A), c(0x5E7F5A), 0.15, 0.3)
        for (i in 0 until 16) s.box(-w * 0.38 + i * w * 0.05, -d * 0.1, w * 0.038, d * 0.14, c(0x5E7F5A), null, 0.0)
        for (i in 0 until 16) s.box(-w * 0.38 + i * w * 0.05, d * 0.12, w * 0.038, d * 0.14, c(0x5E7F5A), null, 0.0)
    }

    private fun module(comp: Component, s: ShapeList, w: Double, d: Double) {
        val rgb = comp.model3d.rgb
        val isPot = comp.footprint.name.startsWith("Pot") || comp.footprint.name.startsWith("Trimmer")
        s.box(0.0, 0.0, w, d, c(rgb), darken(rgb, 0.6), 0.2, 0.8)
        if (isPot) {
            s.circle(0.0, 0.0, min(w, d) * 0.33, c(0xC9A24B), c(0x8E6B1E), 0.15); s.line(-d * 0.25, 0.0, d * 0.25, 0.0, 0.4, c(0x4A3A10))
        } else {
            comp.footprint.pads.forEach { s.box(it.offset.x, it.offset.y, 1.1, 1.1, c(0xD6AE52), c(0x8E6B1E), 0.06) }
            s.text(comp.value, 0.0, if (d > 12) d * 0.28 else 0.0, fit(comp.value, w * 0.8, 2.4), label, bold = true)
        }
    }
}
