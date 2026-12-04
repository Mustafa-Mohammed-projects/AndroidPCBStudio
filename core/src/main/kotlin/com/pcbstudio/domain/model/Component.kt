package com.pcbstudio.domain.model

import com.pcbstudio.domain.graphics.Bounds
import com.pcbstudio.domain.graphics.Shape
import com.pcbstudio.domain.graphics.boundsOf

/** Library category. */
enum class Category {
    RESISTOR, CAPACITOR, INDUCTOR, DIODE, TRANSISTOR, IC, MODULE, CONNECTOR, CRYSTAL,
    RELAY, TRANSFORMER, SENSOR, DISPLAY, SWITCH, MISC, POWER, SOURCE, OPTO, MOTOR,
}

/** Side of the symbol body a pin sits on. */
enum class PinSide { LEFT, RIGHT, UP, DOWN }

/** A symbol pin. [offset] is the wire connection point relative to the symbol origin. */
data class Pin(val number: String, val name: String, val offset: Point, val side: PinSide = PinSide.LEFT)

/** Schematic symbol: drawn [shapes] (theme roles) plus connection [pins]. */
data class Symbol(val pins: List<Pin>, val shapes: List<Shape>) {
    /** Extent of the drawing and its pins. */
    val bounds: Bounds by lazy { boundsOf(shapes, pins.map { it.offset }) }
    val width: Double get() = bounds.width
    val height: Double get() = bounds.height
}

/** Pad outline inside a footprint. */
data class FootprintPad(
    val number: String, val offset: Point, val diameter: Double, val drill: Double = 0.0,
    val shape: PadShape = if (drill == 0.0) PadShape.RECT else PadShape.ROUND,
)

/** Physical land pattern with body dimensions (x by y seen from above, z = height). */
data class Footprint(
    val name: String,
    val pads: List<FootprintPad>,
    val bodyWidth: Double,
    val bodyDepth: Double,
    val bodyHeight: Double,
)

/** Shape used by the procedural 3D mesh generator. */
enum class BodyShape { BOX, CYLINDER }

/** Parametric 3D model description; meshes (and GLB files) are generated from it. */
data class Model3D(
    val shape: BodyShape,
    val rgb: Int,
    /** Imported geometry (millimetres, Y up, origin at the part centre). When set it replaces the procedural body. */
    val meshes: List<com.pcbstudio.engine.render3d.Mesh>? = null,
)

/**
 * A library part.
 * @property value short text shown under the symbol and on the board (e.g. "10k").
 * @property refPrefix reference prefix (R, C, U...); "#PWR" marks virtual power ports.
 * @property powerNet net name forced by a power port; null for real parts.
 * @property spiceModel null when the built-in simulator cannot simulate the part.
 * @property pinNamesProvided false when pins are only numbered. Always check the datasheet either way.
 */
data class Component(
    val id: String,
    val name: String,
    val value: String,
    val refPrefix: String,
    val category: Category,
    val symbol: Symbol,
    val footprint: Footprint,
    val model3d: Model3D,
    val datasheetUrl: String,
    val spiceModel: String? = null,
    val pinNamesProvided: Boolean = false,
    val powerNet: String? = null,
    /** Name of a user-defined category; null for built-in ones. */
    val customCategory: String? = null,
) {
    /** Category label for lists and filters. */
    val categoryName: String get() = customCategory ?: category.name

    /** True for parts that exist on the board (have pads). */
    val isPhysical: Boolean get() = footprint.pads.isNotEmpty()
}
