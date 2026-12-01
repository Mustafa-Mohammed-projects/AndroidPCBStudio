package com.pcbstudio.engine.library

import com.pcbstudio.domain.model.Footprint
import com.pcbstudio.domain.model.FootprintPad
import com.pcbstudio.domain.model.Point

/**
 * Parametric land patterns. These are approximations for layout and preview; compare them with the
 * manufacturer's recommended land pattern before fabrication.
 */
object Footprints {
    private fun pad(n: Int, x: Double, y: Double, d: Double, drill: Double = 0.0) =
        FootprintPad(n.toString(), Point(x, y), d, drill)

    /** Two-terminal chip package. */
    fun chip(name: String, pitch: Double, padSize: Double, w: Double, d: Double, h: Double) =
        Footprint(name, listOf(pad(1, -pitch / 2, 0.0, padSize), pad(2, pitch / 2, 0.0, padSize)), w, d, h)

    val R0402 = chip("0402", 1.0, 0.6, 1.0, 0.5, 0.35)
    val R0603 = chip("0603", 1.6, 0.9, 1.6, 0.8, 0.45)
    val R0805 = chip("0805", 2.0, 1.2, 2.0, 1.25, 0.6)
    val R1206 = chip("1206", 3.1, 1.5, 3.2, 1.6, 0.6)

    /** Single-row through-hole part; pin 1 is leftmost. */
    fun inline(name: String, pins: Int, pitch: Double, w: Double, d: Double, h: Double,
               padSize: Double = 1.6, drill: Double = 0.9) = Footprint(
        name, (0 until pins).map { pad(it + 1, (it - (pins - 1) / 2.0) * pitch, 0.0, padSize, drill) }, w, d, h,
    )

    /**
     * Two-row package numbered counter-clockwise. [drill] = 0 gives an SMD part (SOIC and similar).
     */
    fun dual(name: String, pins: Int, pitch: Double, rowSpacing: Double, bodyWidth: Double,
             height: Double, padSize: Double, drill: Double = 0.0): Footprint {
        require(pins % 2 == 0)
        val half = pins / 2
        val pads = (0 until pins).map { i ->
            val column = if (i < half) i else pins - 1 - i
            pad(i + 1, (column - (half - 1) / 2.0) * pitch, if (i < half) rowSpacing / 2 else -rowSpacing / 2,
                padSize, drill)
        }
        return Footprint(name, pads, half * pitch, bodyWidth, height)
    }

    /** DIP with 2.54 mm pitch. */
    fun dip(pins: Int, rowSpacing: Double = 7.62) =
        dual("DIP-$pins", pins, 2.54, rowSpacing, rowSpacing - 1.2, 3.5, 1.6, 0.8)

    /** SOIC with 1.27 mm pitch. */
    fun soic(pins: Int) = dual("SOIC-$pins", pins, 1.27, 5.4, 3.9, 1.5, 0.65)
}
