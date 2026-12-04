package com.pcbstudio.engine.drc

import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.library.ComponentLibrary

enum class ErcSeverity { ERROR, WARNING }

/** What an ERC finding is about. The UI turns the code and its [ErcIssue.args] into a localised message. */
enum class ErcCode { UNCONNECTED_PIN, DANGLING_NET, LABEL_CONFLICT, LONELY_LABEL, NO_GROUND, UNKNOWN_PART, NO_PARTS }

/** One finding of the electrical rules check. [args] are the values the message needs (reference, pin, names). */
data class ErcIssue(val severity: ErcSeverity, val code: ErcCode, val args: List<String>, val at: Point)

/**
 * Electrical rules check on the schematic. The library has no electrical pin types (input, output, power), so this
 * checks connectivity and naming only: it cannot find two outputs driving one net or a missing supply.
 */
object ElectricalRuleChecker {
    private val GROUND = Regex("(?i)(GND|AGND|DGND|VSS|0V)")

    fun check(design: Design): List<ErcIssue> {
        val out = ArrayList<ErcIssue>()
        val s = DesignUseCases.withPowerLabels(design)
        val pins = DesignUseCases.pinPositions(design)
        val real = design.schematic.parts.filter { ComponentLibrary.byId(it.componentId)?.powerNet == null }
        if (real.isEmpty()) return listOf(ErcIssue(ErcSeverity.WARNING, ErcCode.NO_PARTS, emptyList(), Point(0.0, 0.0)))

        for (part in real) {
            val comp = ComponentLibrary.byId(part.componentId)
            if (comp == null) {
                out += ErcIssue(ErcSeverity.ERROR, ErcCode.UNKNOWN_PART, listOf(part.ref, part.componentId), part.position)
                continue
            }
            for (pin in comp.symbol.pins) {
                val at = part.position + pin.offset.rotate(part.rotation)
                val wired = s.wires.any { it.segment.distanceTo(at) < 1e-6 }
                val labelled = s.labels.any { it.position.distanceTo(at) < 1e-6 }
                val shared = pins.any { (k, p) -> !k.startsWith(part.ref + ".") && p.distanceTo(at) < 1e-6 }
                if (!wired && !labelled && !shared) {
                    out += ErcIssue(ErcSeverity.WARNING, ErcCode.UNCONNECTED_PIN, listOf(part.ref, pin.name.ifBlank { pin.number }), at)
                }
            }
        }

        val nets = s.nets(pins)
        val owners = pins.mapValues { it.key.substringBefore('.') }
        for ((name, keys) in nets) {
            val here = keys.filter { k -> design.schematic.parts.any { it.ref == owners[k] && ComponentLibrary.byId(it.componentId)?.powerNet == null } }
            val connectedAtAll = here.any { k -> val p = pins.getValue(k); s.wires.any { it.segment.distanceTo(p) < 1e-6 } || s.labels.any { it.position.distanceTo(p) < 1e-6 } }
            if (here.size == 1 && connectedAtAll) {
                val k = here.first()
                out += ErcIssue(ErcSeverity.WARNING, ErcCode.DANGLING_NET, listOf(name, k), pins.getValue(k))
            }
        }
        for ((a, b, at) in s.labelConflicts(pins)) out += ErcIssue(ErcSeverity.ERROR, ErcCode.LABEL_CONFLICT, listOf(a, b), at)
        for (label in design.schematic.labels) {
            val same = design.schematic.labels.count { it.name == label.name }
            val onPin = pins.values.any { it.distanceTo(label.position) < 1e-6 } || design.schematic.wires.any { it.segment.distanceTo(label.position) < 1e-6 }
            if (same == 1 && !onPin) out += ErcIssue(ErcSeverity.WARNING, ErcCode.LONELY_LABEL, listOf(label.name), label.position)
        }
        if (nets.keys.none { GROUND.matches(it) }) {
            out += ErcIssue(ErcSeverity.WARNING, ErcCode.NO_GROUND, emptyList(), Point(0.0, 0.0))
        }
        return out
    }
}
