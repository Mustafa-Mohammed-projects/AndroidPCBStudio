package com.pcbstudio.engine.library

import com.pcbstudio.domain.model.Footprint
import com.pcbstudio.domain.model.FootprintPad
import com.pcbstudio.domain.model.PadShape
import com.pcbstudio.domain.model.Point

/**
 * Parametric land patterns. These are approximations for layout and preview; compare them with the
 * manufacturer's recommended land pattern before fabrication.
 */
object Footprints {
    private fun pad(n: Int, x: Double, y: Double, d: Double, drill: Double = 0.0, square: Boolean = drill == 0.0) =
        FootprintPad(n.toString(), Point(x, y), d, drill, if (square) PadShape.RECT else PadShape.ROUND)

    /** Two-terminal chip package. */
    fun chip(name: String, pitch: Double, padSize: Double, w: Double, d: Double, h: Double) =
        Footprint(name, listOf(pad(1, -pitch / 2, 0.0, padSize), pad(2, pitch / 2, 0.0, padSize)), w, d, h)

    val R0402 = chip("0402", 1.0, 0.6, 1.0, 0.5, 0.35)
    val R0603 = chip("0603", 1.6, 0.9, 1.6, 0.8, 0.45)
    val R0805 = chip("0805", 2.0, 1.2, 2.0, 1.25, 0.6)
    val R1206 = chip("1206", 3.1, 1.5, 3.2, 1.6, 0.6)
    val SOD123 = chip("SOD-123", 3.2, 1.0, 2.7, 1.6, 1.1)
    val SMA = chip("SMA", 4.0, 1.8, 4.3, 2.6, 2.3)

    /** Single-row through-hole part; pin 1 is leftmost and square. */
    fun inline(name: String, pins: Int, pitch: Double, w: Double, d: Double, h: Double,
               padSize: Double = 1.6, drill: Double = 0.9) = Footprint(
        name, (0 until pins).map { pad(it + 1, (it - (pins - 1) / 2.0) * pitch, 0.0, padSize, drill, drill > 0 && it == 0) }, w, d, h,
    )

    /** Three-pin SOT-23: pins 1 and 2 at the bottom, 3 on top. */
    val SOT23 = Footprint("SOT-23", listOf(pad(1, -0.95, 1.0, 0.8), pad(2, 0.95, 1.0, 0.8), pad(3, 0.0, -1.0, 0.8)), 2.9, 1.3, 1.1)

    /** SOT-223 without the tab pad (the tab is the same net as pin 2; connect it on the board if you need the heat sinking). */
    val SOT223 = Footprint("SOT-223", listOf(pad(1, -2.3, 3.15, 1.0), pad(2, 0.0, 3.15, 1.0), pad(3, 2.3, 3.15, 1.0)), 6.5, 3.5, 1.7)

    /**
     * Two-row package numbered counter-clockwise from the bottom left. [drill] = 0 gives an SMD part.
     */
    fun dual(name: String, pins: Int, pitch: Double, rowSpacing: Double, bodyWidth: Double,
             height: Double, padSize: Double, drill: Double = 0.0): Footprint {
        require(pins % 2 == 0)
        val half = pins / 2
        val pads = (0 until pins).map { i ->
            val column = if (i < half) i else pins - 1 - i
            pad(i + 1, (column - (half - 1) / 2.0) * pitch, if (i < half) rowSpacing / 2 else -rowSpacing / 2,
                padSize, drill, drill > 0 && i == 0)
        }
        return Footprint(name, pads, half * pitch, bodyWidth, height)
    }

    /** DIP with 2.54 mm pitch. */
    fun dip(pins: Int, rowSpacing: Double = 7.62) =
        dual("DIP-$pins", pins, 2.54, rowSpacing, rowSpacing - 1.2, 3.5, 1.6, 0.8)

    /** SOIC with 1.27 mm pitch. */
    fun soic(pins: Int) = dual("SOIC-$pins", pins, 1.27, 5.4, 3.9, 1.5, 0.65)

    val TO92 = inline("TO-92", 3, 2.54, 4.8, 3.8, 4.8, 1.5, 0.8)
    val TO220 = inline("TO-220", 3, 2.54, 10.0, 4.5, 15.0, 1.9, 1.2)
    val TO220_5 = inline("TO-220-5", 5, 1.7, 10.0, 4.5, 15.0, 1.5, 1.0)
}
