package com.pcbstudio.engine.render2d

import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** Resistor markings: colour bands and the 3-digit SMD code. */
object ResistorCode {
    /** Band colours (RGB) for digits 0..9. */
    val DIGITS = intArrayOf(0x111111, 0x8B4513, 0xD32F2F, 0xF57C00, 0xFBC02D, 0x388E3C, 0x1976D2, 0x7B1FA2, 0x9E9E9E, 0xF5F5F5)
    const val GOLD = 0xC9A227
    const val SILVER = 0xB8B8B8

    /** Parses "4.7k", "10", "1M" into ohms, or null for non-resistor values. */
    fun ohms(value: String): Double? {
        val m = Regex("""^([0-9]+(?:\.[0-9]+)?)\s*([kKMm]?)\s*(?:[RrΩ]|ohm)?$""").matchEntire(value.trim()) ?: return null
        val base = m.groupValues[1].toDoubleOrNull() ?: return null
        return when (m.groupValues[2]) { "k", "K" -> base * 1e3; "M", "m" -> base * 1e6; else -> base }
    }

    private fun split(v: Double): Pair<Int, Int> {
        var e = floor(log10(v)).toInt() - 1
        var digits = (v / 10.0.pow(e)).roundToInt()
        if (digits >= 100) { digits /= 10; e += 1 }
        return digits to e
    }

    /** Four band colours (RGB): two digits, multiplier, 5% gold. Null if [v] is outside 0.1 ohm..99 Gohm. */
    fun bands(v: Double): List<Int>? {
        if (v < 0.1) return null
        val (digits, e) = split(v)
        val mult = when { e == -1 -> GOLD; e == -2 -> SILVER; e in 0..9 -> DIGITS[e]; else -> return null }
        return listOf(DIGITS[digits / 10], DIGITS[digits % 10], mult, GOLD)
    }

    /** EIA SMD marking: "103" for 10k, "4R7" for 4.7 ohm. */
    fun smd(v: Double): String {
        if (v < 10) {
            val tenths = (v * 10).roundToInt()
            return "${tenths / 10}R${tenths % 10}"
        }
        val (digits, e) = split(v)
        return "$digits$e"
    }
}
