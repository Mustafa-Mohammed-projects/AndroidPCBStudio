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
    /** A mechanical (non-plated) hole: no copper, only a drill, listed in its own drill file. */
    val npth: Boolean = false,
) {
    /** Radius used for clearance checks. */
    val radius: Double get() = if (shape == PadShape.RECT) diameter * 0.70711 else diameter / 2

    /** True when the pad has a plated hole and therefore exists on every copper layer. */
    val isThroughHole: Boolean get() = drill > 0.0

    /** Whether this pad has copper on [l]. */
    fun isOn(l: Layer): Boolean = isThroughHole || l == layer
}

/** A single straight copper track. */
/** A copper segment. [color] (0xRRGGBB) overrides the board's trace colour in the realistic 2D view and in 3D. */
data class Trace(val segment: Segment, val width: Double, val layer: Layer, val net: String, val color: Int? = null)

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

/** Per-net overrides of the board-wide rules. Null fields fall back to [DesignRules]. */
data class NetRule(val width: Double? = null, val clearance: Double? = null) {
    val isDefault: Boolean get() = width == null && clearance == null
}

/**
 * A copper pour (ground plane style fill) on [layer] connected to [net]. It fills the board outline minus the edge
 * clearance, keeps its distance from copper of other nets and touches copper of its own net (no thermal relief).
 * Islands cut off by routing are not removed; the fill is not a substitute for a connectivity check.
 */
data class Pour(val layer: Layer, val net: String, val clearance: Double? = null, val thermal: Boolean = false) {
    /** A floating pour has no net: it keeps clear of all copper and is not connected to anything. */
    val isFloating: Boolean get() = net.isEmpty()

    /** True when copper of [other] must be cleared out of this pour. */
    fun clears(other: String?): Boolean = isFloating || other != net

    companion object { const val FLOATING = "" }
}

/**
 * A mounting hole. [ring] 0 (or not larger than [drill]) makes it a non-plated hole; a larger [ring] is a plated
 * hole with a copper ring of that diameter that belongs to no net.
 */
data class Hole(val center: Point, val drill: Double, val ring: Double = 0.0) {
    val plated: Boolean get() = ring > drill

    companion object {
        /** Common screw sizes: name to drill diameter (clearance hole) in mm. */
        val PRESETS = listOf("M2" to 2.2, "M2.5" to 2.7, "M3" to 3.2, "M4" to 4.3)
    }
}

/** Fabrication stack-up the user can edit: finished board thickness in mm and copper weight in oz/ft². */
data class Stackup(val thickness: Double = 1.6, val copperOz: Double = 1.0) {
    /** Copper thickness in mm (1 oz is about 35 µm). */
    val copperMm: Double get() = copperOz * 0.035

    companion object {
        val THICKNESSES = listOf(0.8, 1.0, 1.2, 1.6, 2.0)
        val COPPER_WEIGHTS = listOf(0.5, 1.0, 2.0)
    }
}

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
    val netRules: Map<String, NetRule> = emptyMap(),
    val pours: List<Pour> = emptyList(),
    val stackup: Stackup = Stackup(),
    /** Closed outline in mm. Empty means the rectangle 0,0..[width],[height]. */
    val outline: List<Point> = emptyList(),
    /** Default trace colour (0xRRGGBB) for traces without their own; null = automatic. */
    val traceColor: Int? = null,
) {
    /** Outline polygon (never empty). */
    val polygon: List<Point>
        get() = if (outline.size >= 3) outline else listOf(Point(0.0, 0.0), Point(width, 0.0), Point(width, height), Point(0.0, height))

    /** Distance from [p] to the board edge: positive inside, negative outside. */
    fun edgeDistance(p: Point): Double = Outlines.signedEdgeDistance(polygon, p)

    /** Trace width for [net]. */
    fun widthOf(net: String?): Double = net?.let { netRules[it]?.width } ?: rules.traceWidth

    /** Clearance that applies around copper of [net]. */
    fun clearanceOf(net: String?): Double = net?.let { netRules[it]?.clearance } ?: rules.clearance

    /** Clearance between copper of nets [a] and [b]: the stricter of the two. */
    fun clearanceBetween(a: String?, b: String?): Double = maxOf(rules.clearance, clearanceOf(a), clearanceOf(b))

    /** Pour clearance for [p]. */
    fun clearanceOf(p: Pour): Double = p.clearance ?: clearanceOf(p.net)

    init {
        require(width > 0 && height > 0) { "Board size must be positive" }
        require(copperLayers in 2..34) { "Copper layers must be 2..34 (top, bottom, 32 inner)" }
    }
}
