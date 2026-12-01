package com.pcbstudio.engine.spice

/** Supported gate functions. */
enum class GateType { AND, OR, NAND, NOR, XOR, NOT }

/** A gate driving signal [output]. */
data class Gate(val type: GateType, val inputs: List<String>, val output: String) {
    init { require(inputs.isNotEmpty() && (type != GateType.NOT || inputs.size == 1)) }

    internal fun eval(v: List<Boolean>): Boolean = when (type) {
        GateType.AND -> v.all { it }
        GateType.OR -> v.any { it }
        GateType.NAND -> !v.all { it }
        GateType.NOR -> !v.any { it }
        GateType.XOR -> v.count { it } % 2 == 1
        GateType.NOT -> !v[0]
    }
}

/** Unit-delay logic simulator. Feedback (latches) is supported; oscillation is reported. */
class LogicSimulator(private val gates: List<Gate>) {
    private val signals = HashMap<String, Boolean>()

    /** Applies [inputs] and iterates until stable. Returns all signal values. */
    fun settle(inputs: Map<String, Boolean>, maxDelta: Int = 100): Map<String, Boolean> {
        signals.putAll(inputs)
        repeat(maxDelta) {
            // Gates update one at a time so cross-coupled latches settle deterministically.
            var changed = false
            for (g in gates) {
                val v = g.eval(g.inputs.map { signals[it] ?: false })
                if (signals[g.output] != v) { signals[g.output] = v; changed = true }
            }
            if (!changed) return HashMap(signals)
        }
        throw SimulationException("Logic circuit does not settle (oscillation)")
    }
}
