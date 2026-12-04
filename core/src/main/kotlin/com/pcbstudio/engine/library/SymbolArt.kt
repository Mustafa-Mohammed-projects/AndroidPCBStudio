package com.pcbstudio.engine.library

import com.pcbstudio.domain.graphics.*
import com.pcbstudio.domain.model.Pin
import com.pcbstudio.domain.model.PinSide
import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.model.Symbol
import kotlin.math.ceil
import kotlin.math.max

/** Symbol family drawn in ANSI style (zig-zag resistor, looped inductor, triangle diode...). */
enum class SymbolKind {
    RES, POT, CAP, CAP_POLAR, IND, DIO, ZENER, SCHOTTKY, LED, NPN, PNP, NMOS, PMOS, OPAMP,
    XTAL, FUSE, PUSH, SPDT, XFMR, BUZZER, MOTOR_S, LDR, OPTO_S, BATTERY, SOURCE_AC, GROUND, RAIL, BOX, HEADER,
}

/** Pin as given by the footprint: its pad number and (maybe empty) name. */
data class PinSpec(val number: String, val name: String)

/** Which pins (by name, else number) go on which side of a box symbol. Unlisted pins are spread automatically. */
data class Layout(
    val left: List<String> = emptyList(), val right: List<String> = emptyList(),
    val top: List<String> = emptyList(), val bottom: List<String> = emptyList(),
)

/** Builds schematic symbols. All pin positions are multiples of 2.54 mm so they sit on the default grid. */
object SymbolArt {
    private const val G = 2.54

    private fun pick(pins: List<PinSpec>, index: Int, vararg names: String): PinSpec {
        for (n in names) pins.firstOrNull { it.name.equals(n, true) }?.let { return it }
        return pins[index.coerceIn(0, pins.lastIndex)]
    }

    private fun pin(s: PinSpec, x: Double, y: Double, side: PinSide) = Pin(s.number, s.name, Point(x, y), side)

    /** @param rail text for [SymbolKind.RAIL] (e.g. "+5V"). */
    fun build(kind: SymbolKind, pins: List<PinSpec>, layout: Layout? = null, rail: String = ""): Symbol {
        val s = ShapeList()
        val out: List<Pin> = when (kind) {
            SymbolKind.RES -> twoPin(s, pins, 7.62) { zigzag(s) }
            SymbolKind.POT -> {
                zigzag(s); s.line(-7.62, 0.0, -5.08, 0.0); s.line(5.08, 0.0, 7.62, 0.0)
                s.line(0.0, -7.62, 0.0, -3.4); s.arrowHead(0.0, -1.9, 0.0, 1.0, 1.8)
                listOf(pin(pick(pins, 0, "CCW"), -7.62, 0.0, PinSide.LEFT), pin(pick(pins, 2, "CW"), 7.62, 0.0, PinSide.RIGHT),
                    pin(pick(pins, 1, "WIPER"), 0.0, -7.62, PinSide.UP))
            }
            SymbolKind.CAP -> twoPin(s, pins, 5.08) {
                s.line(-5.08, 0.0, -0.9, 0.0); s.line(0.9, 0.0, 5.08, 0.0)
                s.line(-0.9, -3.2, -0.9, 3.2, 0.45); s.line(0.9, -3.2, 0.9, 3.2, 0.45)
            }
            SymbolKind.CAP_POLAR -> {
                s.line(-5.08, 0.0, -0.9, 0.0); s.line(1.0, 0.0, 5.08, 0.0)
                s.line(-0.9, -3.2, -0.9, 3.2, 0.45)
                val curve = (-4..4).flatMap { listOf(1.5 - 0.045 * (it * 0.8) * (it * 0.8) * 1.0, it * 0.8) }
                s.poly((0 until curve.size / 2).map { Point(curve[2 * it], curve[2 * it + 1]) }, false, null, Role.BODY, 0.45)
                s.text("+", -3.0, -2.6, 2.0, Role.BODY, bold = true)
                listOf(pin(pick(pins, 0, "+", "A"), -5.08, 0.0, PinSide.LEFT), pin(pick(pins, 1, "-", "K"), 5.08, 0.0, PinSide.RIGHT))
            }
            SymbolKind.IND -> twoPin(s, pins, 7.62) {
                s.line(-7.62, 0.0, -5.08, 0.0); s.line(5.08, 0.0, 7.62, 0.0)
                for (c in listOf(-3.81, -1.27, 1.27, 3.81)) s.arc(c, 0.0, 1.27, 180.0, 180.0, 0.3)
            }
            SymbolKind.DIO, SymbolKind.ZENER, SymbolKind.SCHOTTKY, SymbolKind.LED -> {
                s.line(-5.08, 0.0, -2.0, 0.0); s.line(2.0, 0.0, 5.08, 0.0)
                s.polygon(-2.0, -2.4, -2.0, 2.4, 2.0, 0.0)
                s.line(2.0, -2.4, 2.0, 2.4)
                when (kind) {
                    SymbolKind.ZENER -> { s.line(2.0, -2.4, 1.2, -3.2); s.line(2.0, 2.4, 2.8, 3.2) }
                    SymbolKind.SCHOTTKY -> { s.polyline(1.2, -1.6, 1.2, -2.4, 2.0, -2.4); s.polyline(2.8, 1.6, 2.8, 2.4, 2.0, 2.4) }
                    SymbolKind.LED -> { s.arrow(-0.6, -2.9, 1.6, -5.3); s.arrow(-2.2, -2.1, 0.0, -4.5) }
                    else -> Unit
                }
                listOf(pin(pick(pins, 0, "A"), -5.08, 0.0, PinSide.LEFT), pin(pick(pins, 1, "K"), 5.08, 0.0, PinSide.RIGHT))
            }
            SymbolKind.NPN, SymbolKind.PNP -> {
                s.line(-7.62, 0.0, -1.5, 0.0); s.line(-1.5, -3.0, -1.5, 3.0, 0.5)
                s.polyline(-1.5, -1.2, 2.54, -3.6, 2.54, -7.62); s.polyline(-1.5, 1.2, 2.54, 3.6, 2.54, 7.62)
                if (kind == SymbolKind.NPN) s.arrowHead(1.73, 3.12, 4.04, 2.4, 1.9) else s.arrowHead(-0.69, 1.68, -4.04, -2.4, 1.9)
                listOf(pin(pick(pins, 1, "B"), -7.62, 0.0, PinSide.LEFT), pin(pick(pins, 0, "C"), 2.54, -7.62, PinSide.UP),
                    pin(pick(pins, 2, "E"), 2.54, 7.62, PinSide.DOWN))
            }
            SymbolKind.NMOS, SymbolKind.PMOS -> {
                s.line(-7.62, 0.0, -2.2, 0.0); s.line(-2.2, -3.0, -2.2, 3.0, 0.5)
                for ((a, b) in listOf(-3.0 to -1.7, -0.9 to 0.9, 1.7 to 3.0)) s.line(-0.9, a, -0.9, b, 0.5)
                s.polyline(-0.9, -2.54, 2.54, -2.54, 2.54, -7.62); s.polyline(-0.9, 2.54, 2.54, 2.54, 2.54, 7.62)
                s.polyline(-0.9, 0.0, 2.54, 0.0, 2.54, 2.54)
                if (kind == SymbolKind.NMOS) s.arrowHead(-0.9, 0.0, -1.0, 0.0, 1.7) else s.arrowHead(1.0, 0.0, 1.0, 0.0, 1.7)
                listOf(pin(pick(pins, 1, "G"), -7.62, 0.0, PinSide.LEFT), pin(pick(pins, 0, "D"), 2.54, -7.62, PinSide.UP),
                    pin(pick(pins, 2, "S"), 2.54, 7.62, PinSide.DOWN))
            }
            SymbolKind.OPAMP -> {
                s.polygon(-5.08, -5.08, -5.08, 5.08, 5.08, 0.0, fill = Role.FILL)
                s.line(-7.62, -2.54, -5.08, -2.54); s.line(-7.62, 2.54, -5.08, 2.54); s.line(5.08, 0.0, 7.62, 0.0)
                s.line(0.0, -7.62, 0.0, -2.54); s.line(0.0, 7.62, 0.0, 2.54)
                s.text("−", -3.9, -2.54, 2.0, Role.BODY, bold = true); s.text("+", -3.9, 2.54, 2.0, Role.BODY, bold = true)
                listOf(pin(pick(pins, 1, "IN-"), -7.62, -2.54, PinSide.LEFT), pin(pick(pins, 2, "IN+"), -7.62, 2.54, PinSide.LEFT),
                    pin(pick(pins, 5, "OUT"), 7.62, 0.0, PinSide.RIGHT), pin(pick(pins, 6, "V+"), 0.0, -7.62, PinSide.UP),
                    pin(pick(pins, 3, "V-"), 0.0, 7.62, PinSide.DOWN))
            }
            SymbolKind.XTAL -> twoPin(s, pins, 5.08) {
                s.line(-5.08, 0.0, -1.6, 0.0); s.line(1.6, 0.0, 5.08, 0.0)
                s.line(-1.6, -2.6, -1.6, 2.6, 0.45); s.line(1.6, -2.6, 1.6, 2.6, 0.45)
                s.box(0.0, 0.0, 1.5, 3.8, Role.FILL, Role.BODY, 0.3)
            }
            SymbolKind.FUSE -> twoPin(s, pins, 7.62) {
                s.line(-7.62, 0.0, -3.81, 0.0); s.line(3.81, 0.0, 7.62, 0.0)
                s.box(0.0, 0.0, 7.62, 2.4, Role.FILL, Role.BODY, 0.3); s.line(-3.81, 0.0, 3.81, 0.0, 0.2)
            }
            SymbolKind.PUSH -> twoPin(s, pins, 5.08) {
                s.line(-5.08, 0.0, -2.54, 0.0); s.line(2.54, 0.0, 5.08, 0.0)
                s.circle(-2.54, 0.0, 0.45, Role.BODY); s.circle(2.54, 0.0, 0.45, Role.BODY)
                s.line(-3.4, -1.8, 3.4, -1.8); s.line(0.0, -1.8, 0.0, -3.8); s.line(-1.8, -3.8, 1.8, -3.8)
            }
            SymbolKind.SPDT -> {
                s.line(-5.08, 0.0, -2.54, 0.0); s.line(2.54, -2.54, 5.08, -2.54); s.line(2.54, 2.54, 5.08, 2.54)
                s.circle(-2.54, 0.0, 0.45, Role.BODY); s.circle(2.54, -2.54, 0.45, Role.BODY); s.circle(2.54, 2.54, 0.45, Role.BODY)
                s.line(-2.54, 0.0, 2.0, -2.2)
                listOf(pin(pick(pins, 1, "COM"), -5.08, 0.0, PinSide.LEFT), pin(pick(pins, 0, "A"), 5.08, -2.54, PinSide.RIGHT),
                    pin(pick(pins, 2, "B"), 5.08, 2.54, PinSide.RIGHT))
            }
            SymbolKind.XFMR -> {
                for (c in listOf(-3.81, -1.27, 1.27, 3.81)) { s.arc(-5.08, c, 1.27, 270.0, -180.0); s.arc(5.08, c, 1.27, 270.0, 180.0) }
                s.line(-0.6, -5.08, -0.6, 5.08); s.line(0.6, -5.08, 0.6, 5.08)
                s.line(-7.62, -5.08, -5.08, -5.08); s.line(-7.62, 5.08, -5.08, 5.08)
                s.line(5.08, -5.08, 7.62, -5.08); s.line(5.08, 5.08, 7.62, 5.08)
                listOf(pin(pins[0], -7.62, -5.08, PinSide.LEFT), pin(pins[1], -7.62, 5.08, PinSide.LEFT),
                    pin(pins[2], 7.62, -5.08, PinSide.RIGHT), pin(pins[3], 7.62, 5.08, PinSide.RIGHT))
            }
            SymbolKind.BUZZER -> {
                s.rect(-1.5, -2.8, 2.0, 5.6, Role.FILL); s.polygon(0.5, -2.8, 3.4, -5.0, 3.4, 5.0, 0.5, 2.8, fill = Role.FILL)
                s.line(-5.08, -2.54, -1.5, -2.54); s.line(-5.08, 2.54, -1.5, 2.54); s.text("+", -3.4, -3.8, 1.8, Role.BODY, bold = true)
                listOf(pin(pick(pins, 0, "+"), -5.08, -2.54, PinSide.LEFT), pin(pick(pins, 1, "-"), -5.08, 2.54, PinSide.LEFT))
            }
            SymbolKind.MOTOR_S -> {
                s.circle(0.0, 0.0, 4.2, Role.FILL); s.text("M", 0.0, 0.0, 3.4, Role.BODY, bold = true)
                s.line(0.0, -7.62, 0.0, -4.2); s.line(0.0, 4.2, 0.0, 7.62)
                listOf(pin(pins[0], 0.0, -7.62, PinSide.UP), pin(pins[1], 0.0, 7.62, PinSide.DOWN))
            }
            SymbolKind.LDR -> {
                s.circle(0.0, 0.0, 4.6, null); zigzag(s, 0.8)
                s.line(-7.62, 0.0, -5.08, 0.0); s.line(5.08, 0.0, 7.62, 0.0)
                s.arrow(-6.4, -6.6, -3.2, -3.4, 1.2, 0.22); s.arrow(-3.8, -7.4, -0.6, -4.2, 1.2, 0.22)
                listOf(pin(pins[0], -7.62, 0.0, PinSide.LEFT), pin(pins[1], 7.62, 0.0, PinSide.RIGHT))
            }
            SymbolKind.OPTO_S -> {
                s.rect(-5.08, -5.08, 10.16, 10.16, Role.FILL)
                s.line(-7.62, -2.54, -3.0, -2.54); s.line(-7.62, 2.54, -3.0, 2.54)
                s.polyline(-3.0, -2.54, -3.0, -1.6); s.polyline(-3.0, 2.54, -3.0, 1.6)
                s.polygon(-4.4, -1.6, -1.6, -1.6, -3.0, 0.8); s.line(-4.4, 0.8, -1.6, 0.8)
                s.arrow(-0.9, -1.0, 0.9, -1.0, 1.0, 0.2); s.arrow(-0.9, 0.4, 0.9, 0.4, 1.0, 0.2)
                s.line(2.0, -1.5, 2.0, 1.5, 0.5); s.polyline(2.0, -0.6, 4.0, -1.6, 4.0, -2.54, 7.62, -2.54)
                s.polyline(2.0, 0.6, 4.0, 1.6, 4.0, 2.54, 7.62, 2.54); s.arrowHead(3.4, 1.3, 2.0, 1.2, 1.2)
                listOf(pin(pick(pins, 0, "A"), -7.62, -2.54, PinSide.LEFT), pin(pick(pins, 1, "K"), -7.62, 2.54, PinSide.LEFT),
                    pin(pick(pins, 3, "C"), 7.62, -2.54, PinSide.RIGHT), pin(pick(pins, 2, "E"), 7.62, 2.54, PinSide.RIGHT))
            }
            SymbolKind.BATTERY -> twoPin(s, pins, 5.08) {
                s.line(-5.08, 0.0, -1.6, 0.0); s.line(1.6, 0.0, 5.08, 0.0)
                s.line(-1.6, -3.4, -1.6, 3.4, 0.45); s.line(-0.2, -1.8, -0.2, 1.8, 0.7)
                s.line(1.2, -3.4, 1.2, 3.4, 0.45); s.line(2.6, -1.8, 2.6, 1.8, 0.7)
                s.text("+", -3.4, -2.2, 1.6, Role.BODY, bold = true)
            }
            SymbolKind.SOURCE_AC -> {
                s.circle(0.0, 0.0, 4.2, Role.FILL)
                s.polyline(-2.6, 0.0, -1.7, -1.8, -0.6, -2.2, 0.0, 0.0, 0.6, 2.2, 1.7, 1.8, 2.6, 0.0, w = 0.35)
                s.line(0.0, -7.62, 0.0, -4.2); s.line(0.0, 4.2, 0.0, 7.62)
                s.text("+", 2.0, -6.2, 1.6, Role.BODY, bold = true)
                listOf(pin(pins[0], 0.0, -7.62, PinSide.UP), pin(pins[1], 0.0, 7.62, PinSide.DOWN))
            }
            SymbolKind.GROUND -> {
                s.line(0.0, 0.0, 0.0, 2.54); s.line(-2.54, 2.54, 2.54, 2.54, 0.4); s.line(-1.6, 3.7, 1.6, 3.7, 0.4); s.line(-0.7, 4.9, 0.7, 4.9, 0.4)
                listOf(pin(pins[0], 0.0, 0.0, PinSide.UP))
            }
            SymbolKind.RAIL -> {
                s.line(0.0, 0.0, 0.0, -2.54); s.line(-2.0, -2.54, 2.0, -2.54, 0.4)
                s.text(rail, 0.0, -4.4, 1.8, Role.TEXT, bold = true)
                listOf(pin(pins[0], 0.0, 0.0, PinSide.DOWN))
            }
            SymbolKind.BOX -> return box(pins, layout, false)
            SymbolKind.HEADER -> return box(pins, layout, true)
        }
        return Symbol(out, s.shapes)
    }

    private fun twoPin(s: ShapeList, pins: List<PinSpec>, x: Double, draw: () -> Unit): List<Pin> {
        draw()
        return listOf(pin(pins[0], -x, 0.0, PinSide.LEFT), pin(pins[1], x, 0.0, PinSide.RIGHT))
    }

    private fun zigzag(s: ShapeList, amp: Double = 1.0) {
        val y = 1.7 * amp
        s.polyline(-5.08, 0.0, -4.23, -y, -2.54, y, -0.85, -y, 0.85, y, 2.54, -y, 4.23, y, 5.08, 0.0)
        s.line(-7.62, 0.0, -5.08, 0.0); s.line(5.08, 0.0, 7.62, 0.0)
    }

    /** Rectangle symbol with pin names inside and numbers near the pin tips. */
    private fun box(pins: List<PinSpec>, layout: Layout?, singleColumn: Boolean): Symbol {
        val n = pins.size
        val order = PinSide.values().associateWith { ArrayList<Int>() }
        val used = BooleanArray(n)
        fun take(key: String): Int? = (0 until n).firstOrNull { !used[it] && (pins[it].name.equals(key, true) || pins[it].number == key) }
        layout?.let { l ->
            for ((side, keys) in listOf(PinSide.LEFT to l.left, PinSide.RIGHT to l.right, PinSide.UP to l.top, PinSide.DOWN to l.bottom)) {
                keys.forEach { k -> take(k)?.let { used[it] = true; order.getValue(side) += it } }
            }
        }
        val rest = (0 until n).filter { !used[it] }
        if (singleColumn) rest.forEach { order.getValue(PinSide.LEFT) += it } else {
            val leftCount = (rest.size + 1) / 2
            rest.take(leftCount).forEach { order.getValue(PinSide.LEFT) += it }
            rest.drop(leftCount).reversed().forEach { order.getValue(PinSide.RIGHT) += it }
        }
        val left = order.getValue(PinSide.LEFT); val right = order.getValue(PinSide.RIGHT)
        val top = order.getValue(PinSide.UP); val bottom = order.getValue(PinSide.DOWN)
        fun label(i: Int) = pins[i].name.ifEmpty { pins[i].number }
        val charW = 0.95
        // Vertical pin names inside the body need room, so tall names can stretch the box.
        val tbNeed = (top.maxOfOrNull { label(it).length } ?: 0) + (bottom.maxOfOrNull { label(it).length } ?: 0)
        val rowsForText = if (top.isEmpty() && bottom.isEmpty()) 0 else ceil((tbNeed * charW + 3.0) / G).toInt() - 1
        val maxV = max(max(1, max(left.size, right.size)), rowsForText)
        val k = (maxV - 1) / 2
        val topY = -(k + 1) * G
        val botY = (maxV - k) * G
        val inner = (left.maxOfOrNull { label(it).length } ?: 0) * charW + (right.maxOfOrNull { label(it).length } ?: 0) * charW + 3.0
        val tb = max(top.size, bottom.size)
        // Side names must clear the vertical top/bottom names, which sit near x = 0..(tb-1)*G.
        val kxs = (max(1, tb) - 1) / 2
        val txMax = if (tb == 0) 0.0 else (tb - 1 - kxs) * G
        val txMin = if (tb == 0) 0.0 else -kxs * G
        val leftW = (left.maxOfOrNull { label(it).length } ?: 0) * charW
        val rightW = (right.maxOfOrNull { label(it).length } ?: 0) * charW
        val clear = if (tb == 0) 0.0 else max(rightW + 0.9 + max(0.0, txMax) + 1.4, leftW + 0.9 + max(0.0, -txMin) + 1.4)
        val hw = max(2 * G, ceil(max(max(inner, (tb + 1) * G) / 2, clear) / G) * G)
        val reach = 5.08
        val s = ShapeList()
        s.rect(-hw, topY, 2 * hw, botY - topY, Role.FILL, Role.BODY, 0.3)
        val result = ArrayList<Pin>()
        left.forEachIndexed { r, i ->
            val y = (r - k) * G
            s.line(-hw - reach, y, -hw, y)
            s.text(label(i), -hw + 0.9, y, 1.5, Role.PIN_TEXT, TextAnchor.START)
            if (pins[i].name.isNotEmpty()) s.text(pins[i].number, -hw - reach + 0.4, y - 0.8, 1.1, Role.PIN_TEXT, TextAnchor.START)
            result += pin(pins[i], -hw - reach, y, PinSide.LEFT)
        }
        right.forEachIndexed { r, i ->
            val y = (r - k) * G
            s.line(hw, y, hw + reach, y)
            s.text(label(i), hw - 0.9, y, 1.5, Role.PIN_TEXT, TextAnchor.END)
            if (pins[i].name.isNotEmpty()) s.text(pins[i].number, hw + reach - 0.4, y - 0.8, 1.1, Role.PIN_TEXT, TextAnchor.END)
            result += pin(pins[i], hw + reach, y, PinSide.RIGHT)
        }
        val kx = (max(1, tb) - 1) / 2
        top.forEachIndexed { j, i ->
            val x = (j - kx) * G
            s.line(x, topY - reach, x, topY)
            s.text(label(i), x, topY + 0.9, 1.5, Role.PIN_TEXT, TextAnchor.START, rot = 90)
            result += pin(pins[i], x, topY - reach, PinSide.UP)
        }
        bottom.forEachIndexed { j, i ->
            val x = (j - kx) * G
            s.line(x, botY, x, botY + reach)
            s.text(label(i), x, botY - 0.9, 1.5, Role.PIN_TEXT, TextAnchor.START, rot = 270)
            result += pin(pins[i], x, botY + reach, PinSide.DOWN)
        }
        return Symbol(result, s.shapes)
    }
}
