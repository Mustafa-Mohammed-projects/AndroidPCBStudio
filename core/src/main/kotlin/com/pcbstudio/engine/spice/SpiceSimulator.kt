package com.pcbstudio.engine.spice

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Circuit element between nodes [a] and [b]. Node "0" is ground. */
sealed interface Element {
    val a: String
    val b: String

    data class Resistor(override val a: String, override val b: String, val ohms: Double) : Element {
        init { require(ohms > 0) { "Resistance must be positive" } }
    }
    data class Capacitor(override val a: String, override val b: String, val farads: Double, val initialVolts: Double = 0.0) : Element
    data class Inductor(override val a: String, override val b: String, val henries: Double, val initialAmps: Double = 0.0) : Element
    /** Independent voltage source, + at [a]. [wave] gives volts at time t. */
    data class VoltageSource(override val a: String, override val b: String, val freq: Double? = null, val wave: (Double) -> Double) : Element
    /** Current [amps] flows from [a] through the source into [b]. */
    data class CurrentSource(override val a: String, override val b: String, val amps: Double) : Element
    /** Shockley diode, anode [a], cathode [b]. */
    data class Diode(override val a: String, override val b: String, val saturation: Double = 1e-14, val ideality: Double = 1.0) : Element
}

/** Thrown for floating nodes, source loops or non-convergence. */
class SimulationException(message: String) : RuntimeException(message)

/** One time point: node voltages by name. */
data class Sample(val time: Double, val volts: Map<String, Double>)

/**
 * Simplified SPICE: modified nodal analysis, backward Euler integration and Newton-Raphson for
 * diodes. No transistors or IC macro-models yet.
 */
class SpiceSimulator(private val elements: List<Element>) {
    private val nodes = elements.flatMap { listOf(it.a, it.b) }.filter { it != "0" }.distinct()
    private val index = nodes.withIndex().associate { it.value to it.index }
    private val thermal = 0.025852

    private class State(val capVolts: HashMap<Int, Double> = HashMap(), val indAmps: HashMap<Int, Double> = HashMap())

    /** DC operating point: capacitors open, inductors shorted. */
    fun dcOperatingPoint(): Map<String, Double> = voltages(solve(0.0, null, State(), DoubleArray(size(true))))

    /** Transient analysis from 0 to [stop] with fixed [step] (seconds), using initial conditions. */
    fun transient(stop: Double, step: Double, isCancelled: () -> Boolean = { false }): List<Sample> {
        require(step > 0 && stop >= step) { "Need 0 < step <= stop" }
        val count = (stop / step).roundToInt()
        require(count <= 1_000_000) { "Too many time points" }
        val state = State()
        elements.forEachIndexed { i, e ->
            if (e is Element.Capacitor) state.capVolts[i] = e.initialVolts
            if (e is Element.Inductor) state.indAmps[i] = e.initialAmps
        }
        var guess = DoubleArray(size(false))
        val out = ArrayList<Sample>(count)
        for (k in 1..count) {
            if (isCancelled()) break
            val t = k * step
            guess = solve(t, step, state, guess)
            val v = voltages(guess)
            var branch = nodes.size
            elements.forEachIndexed { i, e ->
                val across = (v[e.a] ?: 0.0) - (v[e.b] ?: 0.0)
                when (e) {
                    is Element.Capacitor -> state.capVolts[i] = across
                    is Element.Inductor -> state.indAmps[i] = state.indAmps.getValue(i) + step / e.henries * across
                    is Element.VoltageSource -> branch++
                    else -> Unit
                }
            }
            out += Sample(t, v)
        }
        return out
    }

    private fun voltages(x: DoubleArray): Map<String, Double> =
        HashMap<String, Double>().also { m -> nodes.forEachIndexed { i, n -> m[n] = x[i] }; m["0"] = 0.0 }

    private fun size(dc: Boolean) = nodes.size +
        elements.count { it is Element.VoltageSource || (dc && it is Element.Inductor) }

    private fun solve(t: Double, h: Double?, state: State, start: DoubleArray): DoubleArray {
        val n = size(h == null)
        var x = if (start.size == n) start.copyOf() else DoubleArray(n)
        val nonlinear = elements.any { it is Element.Diode }
        repeat(200) {
            val m = Array(n) { DoubleArray(n + 1) }
            var branch = nodes.size
            fun idx(node: String) = index[node] ?: -1
            fun conductance(a: Int, b: Int, g: Double) {
                if (a >= 0) m[a][a] += g
                if (b >= 0) m[b][b] += g
                if (a >= 0 && b >= 0) { m[a][b] -= g; m[b][a] -= g }
            }
            fun current(from: Int, to: Int, amps: Double) {
                if (from >= 0) m[from][n] -= amps
                if (to >= 0) m[to][n] += amps
            }
            fun source(a: Int, b: Int, volts: Double) {
                val row = branch++
                if (a >= 0) { m[a][row] += 1.0; m[row][a] += 1.0 }
                if (b >= 0) { m[b][row] -= 1.0; m[row][b] -= 1.0 }
                m[row][n] = volts
            }
            elements.forEachIndexed { i, e ->
                val a = idx(e.a)
                val b = idx(e.b)
                when (e) {
                    is Element.Resistor -> conductance(a, b, 1 / e.ohms)
                    is Element.CurrentSource -> current(a, b, e.amps)
                    is Element.VoltageSource -> source(a, b, e.wave(t))
                    is Element.Capacitor -> if (h != null) {
                        val g = e.farads / h
                        conductance(a, b, g)
                        current(b, a, g * state.capVolts.getValue(i))
                    }
                    is Element.Inductor -> if (h == null) source(a, b, 0.0) else {
                        conductance(a, b, h / e.henries)
                        current(a, b, state.indAmps.getValue(i))
                    }
                    is Element.Diode -> {
                        val vt = e.ideality * thermal
                        val raw = (if (a >= 0) x[a] else 0.0) - (if (b >= 0) x[b] else 0.0)
                        // Clamp the linearisation point so the exponential cannot overflow.
                        val vd = minOf(raw, vt * ln(vt / (e.saturation * sqrt(2.0))) + 0.1)
                        val ex = exp(vd / vt)
                        val g = e.saturation * ex / vt + 1e-12
                        conductance(a, b, g)
                        current(a, b, e.saturation * (ex - 1) - g * vd)
                    }
                }
            }
            val next = gauss(m)
            if (!nonlinear) return next
            // Damp node voltage updates to keep Newton stable.
            val damped = DoubleArray(n) { k ->
                if (k < nodes.size) x[k] + (next[k] - x[k]).coerceIn(-0.5, 0.5) else next[k]
            }
            val done = (0 until nodes.size).all { abs(damped[it] - x[it]) < 1e-9 }
            x = damped
            if (done) return x
        }
        throw SimulationException("Newton iteration did not converge at t=$t")
    }

    private fun gauss(m: Array<DoubleArray>): DoubleArray {
        val n = m.size
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (abs(m[r][c]) > abs(m[p][c])) p = r
            if (abs(m[p][c]) < 1e-15) throw SimulationException("Singular matrix: floating node or source loop")
            val tmp = m[c]; m[c] = m[p]; m[p] = tmp
            for (r in c + 1 until n) {
                val f = m[r][c] / m[c][c]
                if (f != 0.0) for (k in c..n) m[r][k] -= f * m[c][k]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = m[r][n]
            for (k in r + 1 until n) s -= m[r][k] * x[k]
            x[r] = s / m[r][r]
        }
        return x
    }
}
