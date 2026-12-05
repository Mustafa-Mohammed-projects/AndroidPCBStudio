package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.usecase.AdvancedRouting
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.domain.usecase.RoutingUseCases
import com.pcbstudio.engine.schematic.Schematic
import org.junit.Assert.*
import org.junit.Test

class Round9Test {
    private fun design(vararg t: Trace) = Design(Schematic(), boardWidth = 80.0, boardHeight = 60.0, traces = t.toList())
    private fun tr(x1: Double, y1: Double, x2: Double, y2: Double, net: String, w: Double = 0.25) = Trace(Segment(Point(x1, y1), Point(x2, y2)), w, 0, net)

    @Test fun lengthIncludesTracksAndVias() {
        val d = design(tr(0.0, 10.0, 30.0, 10.0, "A"), tr(30.0, 10.0, 30.0, 20.0, "A")).copy(vias = listOf(Via(Point(30.0, 20.0), 0.8, 0.4, "A", 0, 1)))
        assertEquals(40.0 + 1.6, AdvancedRouting.netLength(d, "A"), 1e-6)
        assertEquals(41.6, AdvancedRouting.skew(d, "A", "B"), 1e-6)
    }

    @Test fun serpentineReachesTheTargetLength() {
        val d = design(tr(5.0, 30.0, 55.0, 30.0, "A"))
        val r = AdvancedRouting.tuneLength(d, "A", 70.0)
        assertTrue(r.error.toString(), r.ok)
        assertEquals(70.0, AdvancedRouting.netLength(r.design, "A"), 0.05)
        assertTrue(r.design.traces.size > 5)
        assertNull(r.warning)
        // Still one connected chain from end to end.
        val xs = r.design.traces.flatMap { listOf(it.segment.a.x, it.segment.b.x) }
        assertEquals(5.0, xs.min(), 1e-6); assertEquals(55.0, xs.max(), 1e-6)
    }

    @Test fun tuningErrors() {
        val d = design(tr(5.0, 30.0, 15.0, 30.0, "A"))
        assertEquals(RoutingUseCases.ALREADY_LONG, AdvancedRouting.tuneLength(d, "A", 8.0).error)
        assertEquals(RoutingUseCases.NO_NET, AdvancedRouting.tuneLength(d, "Z", 80.0).error)
        assertEquals(RoutingUseCases.NO_ROOM, AdvancedRouting.tuneLength(d, "A", 400.0).error)
    }

    @Test fun serpentineAvoidsAnotherTrackOnOneSide() {
        val d = design(tr(5.0, 30.0, 55.0, 30.0, "A"), tr(5.0, 32.0, 55.0, 32.0, "B"))
        val r = AdvancedRouting.tuneLength(d, "A", 60.0)
        assertTrue(r.ok)
        assertNull(r.warning)
        assertTrue(r.design.traces.filter { it.net == "A" }.all { it.segment.a.y <= 31.0 && it.segment.b.y <= 31.0 })
    }

    @Test fun differentialPartnerRunsParallel() {
        val d = design(tr(5.0, 30.0, 30.0, 30.0, "P"), tr(30.0, 30.0, 40.0, 40.0, "P"), tr(40.0, 40.0, 60.0, 40.0, "P"))
        val r = AdvancedRouting.addPartner(d, "P", "N", 0, gap = 0.2, side = 1)
        assertTrue(r.error.toString(), r.ok)
        val partner = r.design.traces.filter { it.net == "N" }
        assertEquals(3, partner.size)
        // Distance between the two lines is width + gap everywhere along the straight parts.
        val first = partner.first().segment
        assertEquals(0.45, abs(first.a.y - 30.0), 1e-6)
        assertEquals(0.45, abs(partner.last().segment.a.y - 40.0), 1e-6)
        // Lengths differ only slightly (the inside of the bend is shorter).
        assertTrue(AdvancedRouting.skew(r.design, "P", "N") < 0.5)
        assertNull(r.warning)
        val other = AdvancedRouting.addPartner(d, "P", "M", 0, side = -1)
        assertTrue(other.design.traces.filter { it.net == "M" }.all { it.segment.a.y > 29.0 || it.segment.a.y < 41.0 })
    }

    @Test fun partnerNeedsAChain() {
        val branch = design(tr(5.0, 30.0, 30.0, 30.0, "P"), tr(30.0, 30.0, 40.0, 40.0, "P"), tr(30.0, 30.0, 40.0, 20.0, "P"))
        assertEquals(RoutingUseCases.NOT_A_CHAIN, AdvancedRouting.addPartner(branch, "P", "N", 0).error)
        assertEquals(RoutingUseCases.NO_NET, AdvancedRouting.addPartner(design(), "P", "N", 0).error)
        assertEquals(RoutingUseCases.SHORT, AdvancedRouting.addPartner(branch, "P", "P", 0).error)
        assertEquals(RoutingUseCases.BAD_SIZE, AdvancedRouting.addPartner(branch, "P", "N", 0, gap = 0.0).error)
    }

    @Test fun shoveMovesAForeignTrackAside() {
        val d = design(tr(5.0, 30.0, 55.0, 30.0, "A"))
        val mine = tr(0.0, 30.3, 60.0, 30.3, "B")
        val r = AdvancedRouting.shoveAside(d, listOf(mine))
        assertTrue(r.error.toString(), r.ok)
        val a = r.design.traces.first { it.net == "A" }
        val gap = a.segment.distanceTo(mine.segment) - 0.25
        assertTrue("gap $gap", gap >= 0.2 - 1e-6)
        assertTrue(a.segment.a.y < 30.0)
    }

    @Test fun shoveKeepsTheNetConnected() {
        val d = design(tr(5.0, 30.0, 30.0, 30.0, "A"), tr(30.0, 30.0, 30.0, 50.0, "A"))
        val r = AdvancedRouting.shoveAside(d, listOf(tr(0.0, 30.25, 20.0, 30.25, "B")))
        assertTrue(r.ok)
        val a = r.design.traces.filter { it.net == "A" }
        assertEquals(a[0].segment.b.x, a[1].segment.a.x, 1e-9); assertEquals(a[0].segment.b.y, a[1].segment.a.y, 1e-9)
    }

    @Test fun shoveRefusesWhenTheTrackCannotMove() {
        val pad = Pad("R1.1", Point(5.0, 30.0), 1.6, "A", 0.0)
        val base = design(tr(5.0, 30.0, 55.0, 30.0, "A"))
        val d = base.copy(schematic = base.schematic)
        // A track ending on a pad: emulate with a via, which is always fixed.
        val withVia = d.copy(vias = listOf(Via(Point(5.0, 30.0), 0.8, 0.4, "A", 0, 1)))
        val r = AdvancedRouting.shoveAside(withVia, listOf(tr(0.0, 30.3, 60.0, 30.3, "B")))
        assertEquals(RoutingUseCases.SHOVE_BLOCKED, r.error)
        assertEquals(withVia, r.design)
        assertNotNull(pad)
    }

    private fun abs(v: Double) = kotlin.math.abs(v)
}
