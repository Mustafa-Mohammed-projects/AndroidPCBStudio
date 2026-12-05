package com.pcbstudio.domain.model

import com.pcbstudio.engine.schematic.Schematic

/** Position and orientation of a footprint on the board. */
data class LayoutEntry(val at: Point, val rotation: Int = 0)

/** Everything saved in one project. [layout] is keyed by part reference (R1, U1, ...). */
data class Design(
    val schematic: Schematic = Schematic(),
    val layout: Map<String, LayoutEntry> = emptyMap(),
    val traces: List<Trace> = emptyList(),
    val vias: List<Via> = emptyList(),
    val boardWidth: Double = 100.0,
    val boardHeight: Double = 80.0,
    /** Copper layers the user chose: 1 (single sided), 2 or 4. */
    val copperLayers: Int = 2,
    /** Per-net trace width and clearance (net classes). */
    val netRules: Map<String, NetRule> = emptyMap(),
    val pours: List<Pour> = emptyList(),
    val stackup: Stackup = Stackup(),
    /** Board outline polygon in mm; empty means a rectangle of [boardWidth] x [boardHeight]. */
    val outline: List<Point> = emptyList(),
    /** Default trace colour (0xRRGGBB); null = automatic. */
    val traceColor: Int? = null,
    /** Mounting holes. */
    val holes: List<Hole> = emptyList(),
    /** Unit prices typed in by the user, by library part id (used by the BOM). */
    val prices: Map<String, Double> = emptyMap(),
) {
    /** Layers of the [Board]: a single-sided board is a two-layer board that only routes on the bottom. */
    val boardLayers: Int get() = maxOf(2, copperLayers)

    companion object { val LAYER_CHOICES = listOf(1, 2, 4) }
}

/** Project list entry. */
data class ProjectInfo(val id: Long, val name: String, val updatedAt: Long)
