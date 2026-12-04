package com.pcbstudio.domain.model

/** Copper layer index: 0 is Top, `copperLayers - 1` is Bottom. */
typealias Layer = Int

/** Pad outline. */
enum class PadShape { ROUND, RECT }

/**
 * A copper pad in absolute board coordinates.
 * For routing and DRC every pad is a circle of [radius]; square pads use the circumscribed circle, which is conservative.
 * @property drill hole diameter; 0 means SMD (present only on [layer]).
 * @property diameter pad size (the side of a square pad).
 */
data class Pad(
    val id: String,
    val center: Point,
    val diameter: Double,
    val net: String?,
    val drill: Double = 0.0,
    val layer: Layer = 0,
    val shape: PadShape = PadShape.ROUND,
) {
    /** Radius used for clearance checks. */
    val radius: Double get() = if (shape == PadShape.RECT) diameter * 0.70711 else diameter / 2

    /** True when the pad has a plated hole and therefore exists on every copper layer. */
    val isThroughHole: Boolean get() = drill > 0.0

    /** Whether this pad has copper on [l]. */
    fun isOn(l: Layer): Boolean = isThroughHole || l == layer
}

/** A single straight copper track. */
data class Trace(val segment: Segment, val width: Double, val layer: Layer, val net: String)

/** Via construction type. */
enum class ViaType { THROUGH, BLIND, BURIED }

/** A plated hole joining copper layers [fromLayer]..[toLayer] inclusive. */
data class Via(
    val center: Point,
    val diameter: Double,
    val drill: Double,
    val net: String,
    val fromLayer: Layer,
    val toLayer: Layer,
) {
    /** Whether the via has copper on [l]. */
    fun isOn(l: Layer): Boolean = l in fromLayer..toLayer

    /** Derives the via type for a board with [copperLayers] layers. */
    fun type(copperLayers: Int): ViaType {
        val outer = (if (fromLayer == 0) 1 else 0) + (if (toLayer == copperLayers - 1) 1 else 0)
        return when (outer) {
            2 -> ViaType.THROUGH
            1 -> ViaType.BLIND
            else -> ViaType.BURIED
        }
    }
}

/** Manufacturing constraints, in millimetres. Defaults suit common low-cost fabs; verify with yours. */
data class DesignRules(
    val clearance: Double = 0.2,
    val minTraceWidth: Double = 0.15,
    val traceWidth: Double = 0.25,
    val viaDiameter: Double = 0.6,
    val viaDrill: Double = 0.3,
    val minDrill: Double = 0.2,
    val minAnnularRing: Double = 0.13,
    val edgeClearance: Double = 0.3,
)

/** A rectangular board with its copper. Immutable: edits produce copies, which makes undo trivial. */
data class Board(
    val width: Double,
    val height: Double,
    val copperLayers: Int = 2,
    val pads: List<Pad> = emptyList(),
    val traces: List<Trace> = emptyList(),
    val vias: List<Via> = emptyList(),
    val rules: DesignRules = DesignRules(),
    /** Only the bottom layer is routable and no vias are used. */
    val singleSided: Boolean = false,
) {
    init {
        require(width > 0 && height > 0) { "Board size must be positive" }
        require(copperLayers in 2..34) { "Copper layers must be 2..34 (top, bottom, 32 inner)" }
    }
}
