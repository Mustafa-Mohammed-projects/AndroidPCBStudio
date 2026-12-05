package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.domain.usecase.RoutingUseCases
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.drc.ViolationType
import com.pcbstudio.engine.gerber.GerberExporter
import com.pcbstudio.engine.pour.PourGeometry
import com.pcbstudio.engine.render2d.PcbScene
import com.pcbstudio.engine.render2d.PcbStyle
import com.pcbstudio.engine.render3d.MeshFactory
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.utils.ProjectCodec
import org.junit.Assert.*
import org.junit.Test

class Round6Test {
    private fun empty(w: Double = 60.0, h: Double = 40.0) = Design(Schematic(), boardWidth = w, boardHeight = h)

    private fun padBoard(pour: Pour, extra: List<Trace> = emptyList()) = Board(
        60.0, 40.0,
        pads = listOf(
            Pad("A.1", Point(20.0, 20.0), 1.8, "GND", 1.0),
            Pad("B.1", Point(40.0, 20.0), 1.8, "SIG", 1.0),
        ),
        traces = extra, pours = listOf(pour),
    )

    // ---- mounting holes ---------------------------------------------------------------------------------------------

    @Test fun mountingHolesAreValidatedAndEditable() {
        val d = empty()
        val r = RoutingUseCases.addHole(d, Point(5.0, 5.0), 3.2)
        assertTrue(r.ok); assertEquals(1, r.design.holes.size)
        assertEquals(RoutingUseCases.BAD_HOLE, RoutingUseCases.addHole(d, Point(0.5, 0.5), 3.2).error)
        assertEquals(RoutingUseCases.BAD_HOLE, RoutingUseCases.addHole(r.design, Point(6.0, 5.0), 3.2).error)
        assertEquals(RoutingUseCases.BAD_SIZE, RoutingUseCases.addHole(d, Point(20.0, 20.0), 0.0).error)
        assertEquals(0, RoutingUseCases.holeAt(r.design, Point(5.5, 5.0)))
        assertEquals(-1, RoutingUseCases.holeAt(r.design, Point(30.0, 30.0)))
        val moved = RoutingUseCases.moveHole(r.design, 0, Point(10.0, 10.0))
        assertEquals(Point(10.0, 10.0), moved.design.holes[0].center)
        assertTrue(RoutingUseCases.removeHole(r.design, 0).holes.isEmpty())
        val four = RoutingUseCases.cornerHoles(d, 3.2)
        assertEquals(4, four.design.holes.size)
    }

    @Test fun holesBecomeNetlessPadsAndDrills() {
        var d = empty()
        d = RoutingUseCases.addHole(d, Point(5.0, 5.0), 3.2).design        // unplated
        d = RoutingUseCases.addHole(d, Point(55.0, 35.0), 3.2, 6.0).design // plated
        val b = DesignUseCases.board(d)
        assertEquals(2, b.pads.size)
        assertTrue(b.pads[0].npth); assertFalse(b.pads[1].npth)
        assertNull(b.pads[1].net)
        val files = GerberExporter().export(b)
        val npth = files.entries.first { it.key.endsWith("-NPTH.drl") }.value
        assertTrue(npth.contains("X5.000Y5.000"))
        assertFalse(files.entries.first { it.key.endsWith("-PTH.drl") }.value.contains("X5.000Y5.000"))
        assertTrue(files.entries.first { it.key.endsWith("-PTH.drl") }.value.contains("X55.000Y35.000"))
        // The unplated hole has no copper flash or mask opening, the plated one has both.
        val top = files.entries.first { it.key.endsWith("F_Cu.gtl") }.value
        assertTrue(top.contains("C,6.000000"))
        assertFalse(top.contains("C,3.200000"))
    }

    @Test fun holesAreCheckedByDrc() {
        var d = empty()
        d = RoutingUseCases.addHole(d, Point(5.0, 5.0), 3.2, 6.0).design
        val ok = DesignRuleChecker().check(DesignUseCases.board(d))
        assertTrue(ok.toString(), ok.none { it.type == ViolationType.ANNULAR_RING || it.type == ViolationType.DRILL })
        val tooClose = DesignUseCases.board(d).copy(vias = listOf(Via(Point(7.0, 5.0), 0.6, 0.3, "X", 0, 1)))
        assertTrue(DesignRuleChecker().check(tooClose).any { it.type == ViolationType.HOLE_SPACING || it.type == ViolationType.CLEARANCE || it.type == ViolationType.SHORT })
    }

    @Test fun holesSurviveSaveAndLoad() {
        var d = empty()
        d = RoutingUseCases.addHole(d, Point(5.0, 5.0), 3.2).design
        d = RoutingUseCases.addHole(d, Point(55.0, 35.0), 3.2, 6.0).design
        val back = ProjectCodec.decode(ProjectCodec.encode(d))
        assertEquals(d.holes, back.holes)
    }

    @Test fun holesAppearIn2dAnd3d() {
        var d = empty()
        d = RoutingUseCases.addHole(d, Point(5.0, 5.0), 3.2).design
        val b = DesignUseCases.board(d)
        assertTrue(PcbScene.build(b, emptyList(), PcbStyle(), "x", emptyList(), null).isNotEmpty())
        assertTrue(MeshFactory.board(b).isNotEmpty())
    }

    // ---- thermal relief and islands ----------------------------------------------------------------------------------

    @Test fun thermalReliefOnlyForThroughHolePadsOfThePourNet() {
        val off = padBoard(Pour(0, "GND"))
        assertTrue(PourGeometry.thermals(off, off.pours[0]).isEmpty())
        val on = padBoard(Pour(0, "GND", thermal = true))
        val t = PourGeometry.thermals(on, on.pours[0])
        assertEquals(1, t.size)
        assertEquals(Point(20.0, 20.0), t[0].center)
        assertEquals(4, t[0].spokes.size)
        assertTrue(t[0].clearRadius > 0.9)
        val floating = padBoard(Pour(0, Pour.FLOATING, thermal = true))
        assertTrue(PourGeometry.thermals(floating, floating.pours[0]).isEmpty())
    }

    @Test fun thermalReliefReachesGerberAndMeshes() {
        val b = padBoard(Pour(0, "GND", thermal = true))
        val plain = GerberExporter().export(padBoard(Pour(0, "GND"))).entries.first { it.key.endsWith("F_Cu.gtl") }.value
        val relief = GerberExporter().export(b).entries.first { it.key.endsWith("F_Cu.gtl") }.value
        assertTrue(relief.length > plain.length)
        val a = MeshFactory.board(padBoard(Pour(0, "GND"))).sumOf { it.vertexCount }
        val c = MeshFactory.board(b).sumOf { it.vertexCount }
        assertTrue(c > a)
        assertTrue(PcbScene.build(b, emptyList(), PcbStyle(), "x", emptyList(), null).isNotEmpty())
    }

    @Test fun islandsCutOffByForeignTracesAreRemoved() {
        // A SIG trace splits the board; GND pad lives on the left, so the right half is an island.
        val wall = Trace(Segment(Point(30.0, -5.0), Point(30.0, 45.0)), 1.0, 0, "SIG")
        val b = padBoard(Pour(0, "GND"), listOf(wall)).copy(pads = listOf(Pad("A.1", Point(10.0, 20.0), 1.8, "GND", 1.0)))
        val islands = PourGeometry.islands(b, b.pours[0])
        assertTrue(islands.isNotEmpty())
        assertTrue(islands.all { it.x0 > 29.0 })
        val area = islands.sumOf { (it.x1 - it.x0) * (it.y1 - it.y0) }
        assertTrue(area > 25 * 38 * 0.9)
    }

    @Test fun connectedPoursHaveNoIslands() {
        val b = padBoard(Pour(0, "GND"))
        assertTrue(PourGeometry.islands(b, b.pours[0]).isEmpty())
        val f = padBoard(Pour(0, Pour.FLOATING))
        assertTrue(PourGeometry.islands(f, f.pours[0]).isEmpty())
    }

    @Test fun islandsAreCutOutOfGerber() {
        val wall = Trace(Segment(Point(30.0, -5.0), Point(30.0, 45.0)), 1.0, 0, "SIG")
        val b = padBoard(Pour(0, "GND"), listOf(wall)).copy(pads = listOf(Pad("A.1", Point(10.0, 20.0), 1.8, "GND", 1.0)))
        val cu = GerberExporter().export(b).entries.first { it.key.endsWith("F_Cu.gtl") }.value
        assertTrue(cu.split("G36*").size - 1 >= 3)
    }

    @Test fun thermalFlagSurvivesSaveAndLoad() {
        val d = empty().copy(pours = listOf(Pour(0, "GND", null, true), Pour(1, "", null, false)))
        assertEquals(d.pours, ProjectCodec.decode(ProjectCodec.encode(d)).pours)
        val toggled = RoutingUseCases.setThermal(d, 1, true)
        assertTrue(toggled.pours.all { it.thermal })
        assertTrue(RoutingUseCases.setPour(toggled, 0, "GND").pours.first { it.layer == 0 }.thermal)
    }
}
