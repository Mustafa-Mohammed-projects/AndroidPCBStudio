package com.pcbstudio.engine.spice

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Circuit element between nodes [a] and [b]. Node "0" is ground. */
sealed interface Element {
    val a: String
    val b: String

    /** All nodes the element touches (devices with three or more terminals override this). */
    val terminals: List<String> get() = listOf(a, b)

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

    /** Bipolar transistor (Ebers-Moll, no Early effect). [pnp] flips polarity. */
    data class Bjt(
        val collector: String, val base: String, val emitter: String, val pnp: Boolean = false,
        val saturation: Double = 1e-14, val betaF: Double = 200.0, val betaR: Double = 2.0,
    ) : Element {
        override val a: String get() = collector
        override val b: String get() = emitter
        override val terminals: List<String> get() = listOf(collector, base, emitter)
        init { require(betaF > 0 && betaR > 0 && saturation > 0) { "Transistor parameters must be positive" } }
    }

    /** Level-1 MOSFET. [vth] and [kp] (A/V^2) are magnitudes; [pmos] flips polarity. */
    data class Mosfet(
        val drain: String, val gate: String, val source: String, val pmos: Boolean = false,
        val vth: Double = 2.0, val kp: Double = 0.1, val lambda: Double = 0.0,
    ) : Element {
        override val a: String get() = drain
        override val b: String get() = source
        override val terminals: List<String> get() = listOf(drain, gate, source)
        init { require(kp > 0 && vth >= 0) { "MOSFET parameters out of range" } }
    }

    /**
     * Op-amp with a smooth output limited to the supply rails minus [headroom]. Input current is zero. [gbw] is only
     * used by AC analysis (one dominant pole).
     */
    data class OpAmp(
        val out: String, val plus: String, val minus: String, val vpos: String, val vneg: String,
        val gain: Double = 1e5, val headroom: Double = 1.5, val gbw: Double = 1e6,
    ) : Element {
        override val a: String get() = out
        override val b: String get() = "0"
        override val terminals: List<String> get() = listOf(out, plus, minus, vpos, vneg)
        init { require(gain > 1 && headroom >= 0 && gbw > 0) { "Op-amp parameters out of range" } }
    }
}

/** AC analysis result at one frequency: magnitude (V per V of the input source) and phase in degrees per node. */
data class AcPoint(val frequency: Double, val magnitude: Map<String, Double>, val phaseDeg: Map<String, Double>) {
    fun db(node: String): Double = 20 * kotlin.math.log10(maxOf(magnitude[node] ?: 0.0, 1e-12))
}

/** Thrown for floating nodes, source loops or non-convergence. */
class SimulationException(message: String) : RuntimeException(message)

/** One time point: node voltages by name. */
data class Sample(val time: Double, val volts: Map<String, Double>)

/**
 * Simplified SPICE: modified nodal analysis, backward Euler integration and Newton-Raphson for diodes, bipolar and
 * MOS transistors and op-amps, plus small-signal AC analysis around the DC operating point.
 * The models are textbook level (no capacitances, no temperature): use them to see how a circuit behaves, not to sign it off.
 */
class SpiceSimulator(private val elements: List<Element>) {
    private val nodes = elements.flatMap { it.terminals }.filter { it != "0" }.distinct()
    private val index = nodes.withIndex().associate { it.value to it.index }
    private val thermal = 0.025852

    private class State(val capVolts: HashMap<Int, Double> = HashMap(), val indAmps: HashMap<Int, Double> = HashMap())

    /** DC operating point: capacitors open, inductors shorted. */
    fun dcOperatingPoint(): Map<String, Double> = voltages(dcSolution())

    private fun dcSolution(): DoubleArray = solveRobust(0.0, null, State(), DoubleArray(size(true)))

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
            guess = solveRobust(t, step, state, guess)
            val v = voltages(guess)
            var branch = nodes.size
            elements.forEachIndexed { i, e ->
                val across = (v[e.a] ?: 0.0) - (v[e.b] ?: 0.0)
                when (e) {
                    is Element.Capacitor -> state.capVolts[i] = across
                    is Element.Inductor -> state.indAmps[i] = state.indAmps.getValue(i) + step / e.henries * across
                    is Element.VoltageSource, is Element.OpAmp -> branch++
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
        elements.count { it is Element.VoltageSource || it is Element.OpAmp || (dc && it is Element.Inductor) }

    private fun solve(t: Double, h: Double?, state: State, start: DoubleArray): DoubleArray {
        val n = size(h == null)
        var x = if (start.size == n) start.copyOf() else DoubleArray(n)
        val nonlinear = elements.any { it is Element.Diode || it is Element.Bjt || it is Element.Mosfet || it is Element.OpAmp }
        var limit = 0.5
        var prevDelta: DoubleArray? = null
        repeat(600) {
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
                    is Element.CurrentSource -> current(a, b, e.amps * srcScale)
                    is Element.VoltageSource -> source(a, b, e.wave(t) * srcScale)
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
                    is Element.Bjt, is Element.Mosfet -> {
                        val ids = e.terminals.map { idx(it) }
                        val v0 = DoubleArray(ids.size) { k -> if (ids[k] >= 0) x[ids[k]] else 0.0 }
                        val i0 = deviceCurrents(e, v0)
                        val jac = jacobian(e, v0)
                        for (r in ids.indices) {
                            if (ids[r] < 0) continue
                            var rhs = i0[r]
                            for (c in ids.indices) {
                                rhs -= jac[r][c] * v0[c]
                                if (ids[c] >= 0) m[ids[r]][ids[c]] += jac[r][c]
                            }
                            m[ids[r]][n] -= rhs
                        }
                    }
                    is Element.OpAmp -> {
                        val ids = e.terminals.map { idx(it) }
                        val v0 = DoubleArray(ids.size) { k -> if (ids[k] >= 0) x[ids[k]] else 0.0 }
                        val (f0, d) = opAmpOutput(e, v0)
                        val row = branch++
                        // Leakage keeps unused (unconnected) inputs from making the matrix singular.
                        for (k in 1..2) if (ids[k] >= 0) m[ids[k]][ids[k]] += 1e-12
                        if (ids[0] >= 0) { m[ids[0]][row] += 1.0; m[row][ids[0]] += 1.0 }
                        var rhs = f0
                        for (k in 1 until ids.size) {
                            rhs -= d[k] * v0[k]
                            if (ids[k] >= 0) m[row][ids[k]] -= d[k]
                        }
                        m[row][n] = rhs
                    }
                }
            }
            val next = gauss(m)
            if (!nonlinear) return next
            // Damp node voltage updates to keep Newton stable.
            // The step limit shrinks when the update keeps flipping direction (Newton bouncing between two states).
            val delta = DoubleArray(nodes.size) { next[it] - x[it] }
            val reversed = prevDelta != null && delta.indices.sumOf { delta[it] * prevDelta!![it] } < 0
            limit = if (reversed) maxOf(limit * 0.5, 1e-4) else minOf(limit * 1.3, 0.5)
            prevDelta = delta
            val damped = DoubleArray(n) { k ->
                if (k < nodes.size) x[k] + delta[k].coerceIn(-limit, limit) else next[k]
            }
            val done = (0 until nodes.size).all { abs(damped[it] - x[it]) < 1e-9 }
            x = damped
            if (done) return x
        }
        throw SimulationException("Newton iteration did not converge at t=$t")
    }

    /** Scales every independent source; used to walk a stubborn circuit up to its operating point. */
    private var srcScale = 1.0

    /** Plain Newton first; if that fails, ramp the sources from 10% to 100%. */
    private fun solveRobust(t: Double, h: Double?, state: State, start: DoubleArray): DoubleArray {
        srcScale = 1.0; gainCap = Double.POSITIVE_INFINITY
        val hasOpAmp = elements.any { it is Element.OpAmp }
        // A circuit with op-amps starts from a low open-loop gain that is raised step by step: Newton overshoots
        // on a 100000x stage but follows a gentle one.
        if (hasOpAmp && start.all { it == 0.0 }) {
            try {
                var x = start
                for (cap in GAIN_STEPS) { gainCap = cap; x = solve(t, h, state, x) }
                return x
            } catch (e: SimulationException) {
                // fall through to the source-stepping attempt below
            } finally {
                gainCap = Double.POSITIVE_INFINITY
            }
        }
        try {
            return solve(t, h, state, start)
        } catch (e: SimulationException) {
            if (elements.none { it is Element.Bjt || it is Element.Mosfet || it is Element.OpAmp || it is Element.Diode }) throw e
        }
        var x = DoubleArray(size(h == null))
        try {
            for (step in 1..10) {
                srcScale = step / 10.0
                if (hasOpAmp) for (cap in GAIN_STEPS) { gainCap = cap; x = solve(t, h, state, x) }
                else x = solve(t, h, state, x)
            }
        } finally {
            srcScale = 1.0; gainCap = Double.POSITIVE_INFINITY
        }
        return x
    }

    private val GAIN_STEPS = listOf(1.0, 4.0, 16.0, 64.0, 256.0, 1e3, 4e3, 2e4, 1e5, Double.POSITIVE_INFINITY)

    /** Upper limit on op-amp open-loop gain while the solver is working its way to the operating point. */
    private var gainCap = Double.POSITIVE_INFINITY

    private fun vcrit(sat: Double, vt: Double) = vt * ln(vt / (sat * sqrt(2.0))) + 0.1

    /** Currents leaving each terminal of a transistor, for terminal voltages [v] in the order of `terminals`. */
    private fun deviceCurrents(e: Element, v: DoubleArray): DoubleArray = when (e) {
        is Element.Bjt -> {
            // A PNP is an NPN seen with every voltage and current negated.
            val s = if (e.pnp) -1.0 else 1.0
            val vc = s * v[0]; val vb = s * v[1]; val ve = s * v[2]
            val vt = thermal
            val lim = vcrit(e.saturation, vt)
            // Above the limit the exponential continues as its tangent line, so Newton always sees a usable slope.
            fun junction(v: Double) = if (v <= lim) exp(v / vt) - 1 else exp(lim / vt) * (1 + (v - lim) / vt) - 1
            val ef = junction(vb - ve)
            val er = junction(vb - vc)
            val ic = e.saturation * (ef - er) - e.saturation / e.betaR * er + 1e-12 * (vc - ve)
            val ib = e.saturation / e.betaF * ef + e.saturation / e.betaR * er + 1e-12 * (vb - ve)
            doubleArrayOf(s * ic, s * ib, s * -(ic + ib))
        }
        is Element.Mosfet -> {
            val s = if (e.pmos) -1.0 else 1.0
            val vd = s * v[0]; val vg = s * v[1]; val vs = s * v[2]
            // The device is symmetric: the lower terminal acts as the source.
            val flip = vd < vs
            val (dd, ss) = if (flip) vs to vd else vd to vs
            val vgs = vg - ss; val vds = dd - ss; val vov = vgs - e.vth
            val id = when {
                vov <= 0 -> 0.0
                vds < vov -> e.kp * (vov * vds - vds * vds / 2) * (1 + e.lambda * vds)
                else -> e.kp / 2 * vov * vov * (1 + e.lambda * vds)
            } + 1e-12 * (dd - ss)
            val ig = 1e-9 * (vg - vs)
            val drain = if (flip) -id else id
            doubleArrayOf(s * drain, s * ig, s * -(drain + ig))
        }
        else -> DoubleArray(e.terminals.size)
    }

    /** Numerical Jacobian of [deviceCurrents]: `[row][col]` = d(current at terminal row) / d(voltage at terminal col). */
    private fun jacobian(e: Element, v: DoubleArray): Array<DoubleArray> {
        val n = v.size
        val j = Array(n) { DoubleArray(n) }
        for (c in 0 until n) {
            val h = 1e-7 + abs(v[c]) * 1e-9
            val up = v.copyOf().also { it[c] += h }; val dn = v.copyOf().also { it[c] -= h }
            val iu = deviceCurrents(e, up); val id = deviceCurrents(e, dn)
            for (r in 0 until n) j[r][c] = (iu[r] - id[r]) / (2 * h)
        }
        return j
    }

    /** Op-amp output voltage and its derivative with respect to every terminal voltage. */
    private fun opAmpOutput(e: Element.OpAmp, v: DoubleArray): Pair<Double, DoubleArray> {
        fun f(t: DoubleArray): Double {
            val hi = t[3] - e.headroom; val lo = t[4] + e.headroom
            val half = maxOf((hi - lo) / 2, 0.05); val mid = (hi + lo) / 2
            return mid + half * kotlin.math.tanh(minOf(e.gain, gainCap) * (t[1] - t[2]) / half)
        }
        val d = DoubleArray(v.size)
        for (k in 1 until v.size) {
            val h = if (k == 1 || k == 2) 1e-9 else 1e-6
            val up = v.copyOf().also { it[k] += h }; val dn = v.copyOf().also { it[k] -= h }
            d[k] = (f(up) - f(dn)) / (2 * h)
        }
        return f(v) to d
    }

    // ---- AC analysis ------------------------------------------------------------------------------------------------

    /** Log-spaced frequencies from [start] to [stop] Hz with [perDecade] points per decade. */
    fun sweep(start: Double, stop: Double, perDecade: Int = 20): List<Double> {
        require(start > 0 && stop > start && perDecade in 1..200) { "Need 0 < start < stop" }
        val decades = kotlin.math.log10(stop / start)
        val count = (decades * perDecade).roundToInt().coerceAtLeast(1)
        require(count <= 20_000) { "Too many frequency points" }
        return (0..count).map { start * Math.pow(10.0, decades * it / count) }
    }

    /**
     * Small-signal frequency response around the DC operating point. The source at [sourceIndex] among the voltage
     * sources (default: the first one that has a frequency, else the first one) is the 1 V input; every other source is
     * zero. Result values are the ratio to that input.
     */
    fun ac(frequencies: List<Double>, sourceIndex: Int? = null): List<AcPoint> {
        val sources = elements.withIndex().filter { it.value is Element.VoltageSource }
        if (sources.isEmpty()) throw SimulationException("AC analysis needs a voltage source")
        val input = sourceIndex?.let { sources.getOrNull(it) }
            ?: sources.firstOrNull { (it.value as Element.VoltageSource).freq != null } ?: sources.first()
        val dc = dcSolution()
        val n = nodes.size + elements.count { it is Element.VoltageSource || it is Element.OpAmp }
        fun idx(node: String) = index[node] ?: -1
        val out = ArrayList<AcPoint>()
        for (f in frequencies) {
            val w = 2 * PI * f
            val re = Array(n) { DoubleArray(n + 1) }
            val im = Array(n) { DoubleArray(n + 1) }
            var branch = nodes.size
            fun admittance(a: Int, b: Int, gr: Double, gi: Double) {
                if (a >= 0) { re[a][a] += gr; im[a][a] += gi }
                if (b >= 0) { re[b][b] += gr; im[b][b] += gi }
                if (a >= 0 && b >= 0) { re[a][b] -= gr; im[a][b] -= gi; re[b][a] -= gr; im[b][a] -= gi }
            }
            for ((i, e) in elements.withIndex()) {
                val a = idx(e.a); val b = idx(e.b)
                when (e) {
                    is Element.Resistor -> admittance(a, b, 1 / e.ohms, 0.0)
                    is Element.Capacitor -> admittance(a, b, 0.0, w * e.farads)
                    is Element.Inductor -> admittance(a, b, 0.0, -1 / (w * e.henries))
                    is Element.CurrentSource -> Unit
                    is Element.VoltageSource -> {
                        val row = branch++
                        if (a >= 0) { re[a][row] += 1.0; re[row][a] += 1.0 }
                        if (b >= 0) { re[b][row] -= 1.0; re[row][b] -= 1.0 }
                        re[row][n] = if (i == input.index) 1.0 else 0.0
                    }
                    is Element.Diode -> {
                        val vt = e.ideality * thermal
                        val raw = (if (a >= 0) dc[a] else 0.0) - (if (b >= 0) dc[b] else 0.0)
                        val vd = minOf(raw, vcrit(e.saturation, vt))
                        admittance(a, b, e.saturation * exp(vd / vt) / vt + 1e-12, 0.0)
                    }
                    is Element.Bjt, is Element.Mosfet -> {
                        val ids = e.terminals.map { idx(it) }
                        val jac = jacobian(e, DoubleArray(ids.size) { k -> if (ids[k] >= 0) dc[ids[k]] else 0.0 })
                        for (r in ids.indices) for (c in ids.indices) if (ids[r] >= 0 && ids[c] >= 0) re[ids[r]][ids[c]] += jac[r][c]
                    }
                    is Element.OpAmp -> {
                        val ids = e.terminals.map { idx(it) }
                        val (_, d) = opAmpOutput(e, DoubleArray(ids.size) { k -> if (ids[k] >= 0) dc[ids[k]] else 0.0 })
                        val row = branch++
                        for (k in 1..2) if (ids[k] >= 0) re[ids[k]][ids[k]] += 1e-12
                        if (ids[0] >= 0) { re[ids[0]][row] += 1.0; re[row][ids[0]] += 1.0 }
                        val wp = 2 * PI * e.gbw / e.gain
                        val den = 1 + (w / wp) * (w / wp)
                        for (k in 1 until ids.size) {
                            if (ids[k] < 0) continue
                            if (k <= 2) { re[row][ids[k]] -= d[k] / den; im[row][ids[k]] -= -d[k] * (w / wp) / den }
                            else re[row][ids[k]] -= d[k]
                        }
                    }
                }
            }
            val (xr, xi) = complexGauss(re, im)
            val mag = HashMap<String, Double>(); val ph = HashMap<String, Double>()
            nodes.forEachIndexed { k, name ->
                mag[name] = kotlin.math.hypot(xr[k], xi[k]); ph[name] = Math.toDegrees(atan2(xi[k], xr[k]))
            }
            out += AcPoint(f, mag, ph)
        }
        return out
    }

    private fun complexGauss(re: Array<DoubleArray>, im: Array<DoubleArray>): Pair<DoubleArray, DoubleArray> {
        val n = re.size
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (kotlin.math.hypot(re[r][c], im[r][c]) > kotlin.math.hypot(re[p][c], im[p][c])) p = r
            if (kotlin.math.hypot(re[p][c], im[p][c]) < 1e-15) throw SimulationException("Singular matrix: floating node or source loop")
            re[c] = re[p].also { re[p] = re[c] }; im[c] = im[p].also { im[p] = im[c] }
            val dr = re[c][c]; val di = im[c][c]; val dd = dr * dr + di * di
            for (r in c + 1 until n) {
                // factor = m[r][c] / m[c][c]
                val fr = (re[r][c] * dr + im[r][c] * di) / dd; val fi = (im[r][c] * dr - re[r][c] * di) / dd
                if (fr == 0.0 && fi == 0.0) continue
                for (k in c..n) {
                    val tr = fr * re[c][k] - fi * im[c][k]; val ti = fr * im[c][k] + fi * re[c][k]
                    re[r][k] -= tr; im[r][k] -= ti
                }
            }
        }
        val xr = DoubleArray(n); val xi = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var sr = re[r][n]; var si = im[r][n]
            for (k in r + 1 until n) { sr -= re[r][k] * xr[k] - im[r][k] * xi[k]; si -= re[r][k] * xi[k] + im[r][k] * xr[k] }
            val dr = re[r][r]; val di = im[r][r]; val dd = dr * dr + di * di
            xr[r] = (sr * dr + si * di) / dd; xi[r] = (si * dr - sr * di) / dd
        }
        return xr to xi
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
