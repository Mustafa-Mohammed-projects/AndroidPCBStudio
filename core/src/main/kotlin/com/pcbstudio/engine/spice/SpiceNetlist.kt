package com.pcbstudio.engine.spice

import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.library.ComponentLibrary
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** A circuit extracted from the schematic. [skipped] lists parts the simulator cannot model (transistors, ICs...). */
data class Netlist(val elements: List<Element>, val skipped: List<String>, val problems: List<String>, val suggestedStop: Double) {
    /** Node names other than ground, in a stable order. */
    val nodes: List<String> get() = elements.flatMap { listOf(it.a, it.b) }.filter { it != "0" }.distinct().sorted()
}

/** Builds a [Netlist] from the schematic using each part's `spiceModel`, e.g. `R {1} {2} 10k`. */
object SpiceNetlist {
    private val GROUND = Regex("(?i)(GND|AGND|DGND|VSS|0V)")

    /** Fixed voltages of power ports. */
    private fun railVolts(net: String): Double? = when {
        net.equals("VCC", true) -> 5.0
        net.equals("VBAT", true) -> 3.7
        net.equals("VDD", true) -> 3.3
        else -> Regex("""([+-]?)(\d+)V(\d*)""", RegexOption.IGNORE_CASE).matchEntire(net)?.let { m ->
            val v = (m.groupValues[2] + (if (m.groupValues[3].isNotEmpty()) "." + m.groupValues[3] else "")).toDouble()
            if (m.groupValues[1] == "-") -v else v
        }
    }

    /** SPICE number with suffix: 10k, 4.7u, 1MEG, 22p. Returns null when malformed. */
    fun parseValue(text: String): Double? {
        val m = Regex("""([+-]?\d+\.?\d*(?:e[+-]?\d+)?)([a-zA-Z]*)""", RegexOption.IGNORE_CASE).matchEntire(text.trim()) ?: return null
        val base = m.groupValues[1].toDoubleOrNull() ?: return null
        val unit = m.groupValues[2].lowercase()
        val scale = when {
            unit.isEmpty() -> 1.0
            unit.startsWith("meg") -> 1e6
            unit.startsWith("g") -> 1e9
            unit.startsWith("t") -> 1e12
            unit.startsWith("k") -> 1e3
            unit.startsWith("m") -> 1e-3
            unit.startsWith("u") -> 1e-6
            unit.startsWith("n") -> 1e-9
            unit.startsWith("p") -> 1e-12
            unit.startsWith("f") -> 1e-15
            else -> return null
        }
        return base * scale
    }

    fun build(design: Design): Netlist {
        val problems = ArrayList<String>()
        val skipped = ArrayList<String>()
        val schematic = DesignUseCases.withPowerLabels(design)
        val pins = DesignUseCases.pinPositions(design)
        val nets = schematic.nets(pins)
        val netOf = nets.flatMap { (n, keys) -> keys.map { it to n } }.toMap()
        fun node(key: String): String? = netOf[key]?.let { if (GROUND.matches(it)) "0" else it }

        data class Raw(val ref: String, val tokens: List<String>)
        val raws = ArrayList<Raw>()
        val sourceNets = HashSet<String>()
        for (part in design.schematic.parts) {
            val comp = ComponentLibrary.byId(part.componentId) ?: continue
            if (comp.powerNet != null) continue
            val model = comp.spiceModel
            if (model == null) { skipped += "${part.ref} (${comp.value})"; continue }
            // A model may hold several statements separated by ";" (a dual op-amp, for example).
            for (statement in model.split(';').filter { it.isNotBlank() }) {
                val tokens = statement.split(' ').filter { it.isNotBlank() }.map { tok ->
                    if (tok.startsWith("{") && tok.endsWith("}")) {
                        val id = tok.substring(1, tok.length - 1)
                        val pin = comp.symbol.pins.firstOrNull { it.number == id } ?: comp.symbol.pins.firstOrNull { it.name == id }
                        pin?.let { node("${part.ref}.${it.number}") } ?: "?"
                    } else tok
                }
                if (tokens.contains("?")) { problems += "${part.ref}: pin not found"; continue }
                raws += Raw(part.ref, tokens)
            }
        }

        val elements = ArrayList<Element>()
        var stop = 0.0
        for ((ref, t) in raws) {
            try {
                when (t[0]) {
                    "R" -> elements += Element.Resistor(t[1], t[2], parseValue(t[3]) ?: error("value"))
                    "C" -> elements += Element.Capacitor(t[1], t[2], parseValue(t[3]) ?: error("value"))
                    "L" -> elements += Element.Inductor(t[1], t[2], parseValue(t[3]) ?: error("value"))
                    "D" -> {
                        fun opt(k: String) = t.drop(3).firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.let(::parseValue)
                        elements += Element.Diode(t[1], t[2], opt("IS") ?: 1e-14, opt("N") ?: 1.0)
                    }
                    "Q" -> {
                        fun opt(k: String) = t.drop(5).firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.let(::parseValue)
                        elements += Element.Bjt(t[1], t[2], t[3], t[4].equals("PNP", true), opt("IS") ?: 1e-14, opt("BF") ?: 200.0, opt("BR") ?: 2.0)
                    }
                    "M" -> {
                        fun opt(k: String) = t.drop(5).firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.let(::parseValue)
                        elements += Element.Mosfet(t[1], t[2], t[3], t[4].equals("PMOS", true), abs(opt("VTH") ?: 2.0), opt("KP") ?: 0.1, opt("LAMBDA") ?: 0.0)
                    }
                    "X" -> {
                        fun opt(k: String) = t.drop(6).firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.let(::parseValue)
                        // X out in+ in- v+ v- [GAIN=] [HEAD=] [GBW=]
                        elements += Element.OpAmp(t[1], t[2], t[3], t[4], t[5], opt("GAIN") ?: 1e5, opt("HEAD") ?: 1.5, opt("GBW") ?: 1e6)
                    }
                    "V" -> {
                        sourceNets += t[1]
                        when (t[3]) {
                            "DC" -> { val v = parseValue(t[4]) ?: error("value"); elements += Element.VoltageSource(t[1], t[2]) { v } }
                            "SIN" -> {
                                val amp = parseValue(t[4]) ?: error("value"); val f = parseValue(t[5]) ?: error("value")
                                val off = t.getOrNull(6)?.let(::parseValue) ?: 0.0
                                elements += Element.VoltageSource(t[1], t[2], f) { time -> off + amp * sin(2 * PI * f * time) }
                                stop = maxOf(stop, 3.0 / f).coerceAtMost(1.0)
                            }
                            "SQUARE" -> {
                                val amp = parseValue(t[4]) ?: error("value"); val f = parseValue(t[5]) ?: error("value")
                                val duty = t.getOrNull(6)?.let(::parseValue) ?: 0.5
                                elements += Element.VoltageSource(t[1], t[2], f) { time -> if ((time * f) % 1.0 < duty) amp else 0.0 }
                                stop = maxOf(stop, 3.0 / f).coerceAtMost(1.0)
                            }
                            else -> error("source")
                        }
                    }
                    else -> skipped += ref
                }
            } catch (e: IllegalStateException) {
                problems += "$ref: bad model"
            } catch (e: IllegalArgumentException) {
                problems += "$ref: ${e.message}"
            } catch (e: IndexOutOfBoundsException) {
                problems += "$ref: bad model"
            }
        }

        // Power ports act as ideal supplies when no source part already drives that net.
        val hasGround = elements.any { "0" in it.terminals }
        for (net in nets.keys) {
            val volts = railVolts(net) ?: continue
            if (GROUND.matches(net) || net in sourceNets || !hasGround) continue
            if (elements.none { net in it.terminals }) continue
            elements += Element.VoltageSource(net, "0") { volts }
        }
        if (elements.isNotEmpty() && !hasGround) problems += "no ground"
        return Netlist(elements, skipped.distinct(), problems, if (stop == 0.0) 0.01 else stop)
    }
}

/** Summary of one waveform. [frequency] is null when the signal does not cross its mid level at least twice. */
data class WaveStats(val min: Double, val max: Double, val mean: Double, val rms: Double, val frequency: Double?) {
    val peakToPeak: Double get() = max - min
}

object Waveform {
    /** Statistics of node [node] over [samples]. */
    fun stats(samples: List<Sample>, node: String): WaveStats? {
        if (samples.size < 2) return null
        val v = samples.map { it.volts[node] ?: 0.0 }
        val min = v.min(); val max = v.max()
        // Time-weighted mean and rms over uniform steps.
        val mean = v.average()
        val rms = kotlin.math.sqrt(v.sumOf { it * it } / v.size)
        val mid = (min + max) / 2
        val rising = ArrayList<Double>()
        if (max - min > 1e-6) for (i in 1 until v.size) {
            if (v[i - 1] < mid && v[i] >= mid) {
                val f = (mid - v[i - 1]) / (v[i] - v[i - 1])
                rising += samples[i - 1].time + f * (samples[i].time - samples[i - 1].time)
            }
        }
        val freq = if (rising.size >= 2 && rising.last() - rising.first() > 0) (rising.size - 1) / (rising.last() - rising.first()) else null
        return WaveStats(min, max, mean, rms, freq)
    }

    /** Value of [node] at time [t] by linear interpolation. */
    fun valueAt(samples: List<Sample>, node: String, t: Double): Double {
        if (samples.isEmpty()) return 0.0
        val i = samples.indexOfFirst { it.time >= t }
        if (i <= 0) return samples.first().volts[node] ?: 0.0
        val a = samples[i - 1]; val b = samples[i]
        val f = if (abs(b.time - a.time) < 1e-18) 0.0 else (t - a.time) / (b.time - a.time)
        return (a.volts[node] ?: 0.0) * (1 - f) + (b.volts[node] ?: 0.0) * f
    }
}
