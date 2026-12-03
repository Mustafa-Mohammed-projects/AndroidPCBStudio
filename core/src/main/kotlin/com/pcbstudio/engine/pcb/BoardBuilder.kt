package com.pcbstudio.engine.pcb

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.gerber.Placement

/** Turns placed footprints plus a netlist into board pads. */
object BoardBuilder {
    /**
     * @param nets net name to pin keys of the form "REF.PINNUMBER".
     * SMD pads of bottom-side parts are mirrored in X and put on the bottom layer.
     */
    fun pads(parts: List<Placement>, nets: Map<String, Set<String>>, copperLayers: Int = 2): List<Pad> {
        val netOf = nets.filterValues { it.size > 1 }.flatMap { (n, keys) -> keys.map { it to n } }.toMap()
        return parts.flatMap { part ->
            part.component.footprint.pads.map { fp ->
                val local = if (part.bottom) Point(-fp.offset.x, fp.offset.y) else fp.offset
                val key = "${part.ref}.${fp.number}"
                Pad(key, part.at + local.rotate(part.rotation), fp.diameter, netOf[key], fp.drill,
                    if (part.bottom) copperLayers - 1 else 0, fp.shape)
            }
        }
    }
}
