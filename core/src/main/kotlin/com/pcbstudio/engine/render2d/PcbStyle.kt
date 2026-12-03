package com.pcbstudio.engine.render2d

/** Solder mask colour with matching copper-under-mask tint and silkscreen. RGB values. */
enum class BoardColor(val mask: Int, val trace: Int, val silk: Int, val edge: Int) {
    GREEN(0x12703E, 0x3DAA68, 0xF2F2EA, 0xB59B5E),
    BLUE(0x1B4F9C, 0x5C97E6, 0xF2F2EA, 0xB59B5E),
    BLACK(0x1E2023, 0x4C515A, 0xF2F2EA, 0x8A7A55),
    RED(0xB3262E, 0xE87A74, 0xF2F2EA, 0xB59B5E),
    PURPLE(0x5A2A86, 0x9467CC, 0xF2F2EA, 0xB59B5E),
    WHITE(0xE8E8E2, 0xB5B5AC, 0x2A2A2A, 0xB59B5E),
    YELLOW(0xDDAE00, 0xF7DA6B, 0x1E1E1E, 0xB59B5E),
}

/** Exposed copper finish. */
enum class Finish(val base: Int, val light: Int) {
    GOLD(0xD6AE52, 0xF5DC92),
    SILVER(0xC3C8CD, 0xF0F2F4),
}

/** Realistic photo-like view or the editing layout view. */
enum class ViewMode { REALISTIC, LAYOUT }

/** Everything that changes how the board is drawn. */
data class PcbStyle(
    val color: BoardColor = BoardColor.GREEN,
    val finish: Finish = Finish.GOLD,
    val mode: ViewMode = ViewMode.REALISTIC,
    val showTop: Boolean = true,
    val showBottom: Boolean = true,
    val showSilk: Boolean = true,
    val showComponents: Boolean = true,
    val showRatsnest: Boolean = true,
)
