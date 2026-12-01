package com.pcbstudio.domain.model

/** Library category. */
enum class Category {
    RESISTOR, CAPACITOR, INDUCTOR, DIODE, TRANSISTOR, IC, MODULE, CONNECTOR, CRYSTAL,
    RELAY, TRANSFORMER, SENSOR, DISPLAY, SWITCH, MISC,
}

/** A symbol pin. [offset] is relative to the symbol origin. */
data class Pin(val number: String, val name: String, val offset: Point)

/** Schematic symbol: a body rectangle plus pins. */
data class Symbol(val width: Double, val height: Double, val pins: List<Pin>)

/** A footprint pad relative to the footprint origin; [drill] = 0 means SMD. */
data class FootprintPad(val number: String, val offset: Point, val diameter: Double, val drill: Double = 0.0)

/** Physical land pattern with body dimensions. */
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
data class Model3D(val shape: BodyShape, val rgb: Int)

/**
 * A library part.
 * @property spiceModel null when the built-in simulator cannot simulate the part.
 * @property pinNamesProvided false when pins are only numbered. Always check the datasheet either way.
 */
data class Component(
    val id: String,
    val name: String,
    val category: Category,
    val symbol: Symbol,
    val footprint: Footprint,
    val model3d: Model3D,
    val datasheetUrl: String,
    val spiceModel: String? = null,
    val pinNamesProvided: Boolean = false,
)
