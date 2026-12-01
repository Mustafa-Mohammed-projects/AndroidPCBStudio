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
)

/** Project list entry. */
data class ProjectInfo(val id: Long, val name: String, val updatedAt: Long)
