package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.domain.usecase.RoutingUseCases
import com.pcbstudio.domain.usecase.RoutingUseCases.BoardShape
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.drc.ViolationType
import com.pcbstudio.engine.gerber.GerberExporter
import com.pcbstudio.engine.render2d.PcbScene
import com.pcbstudio.engine.render2d.PcbStyle
import com.pcbstudio.engine.render3d.MeshFactory
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.utils.ProjectCodec
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class Round5Test {
    private val smd = "resistor-1k-0805"
    private val th = "resistor-1k-axial-10.16"

    private fun chain(id: String = smd, label: String? = null): Design {
        var s = Schematic()
        for (i in 0 until 2) s = s.addPart(id, "R", Point(i * 25.4, 0.0))
        var d = Design(s, boardWidth = 60.0, boardHeight = 40.0)
        val pins = DesignUseCases.pinPositions(d)
        d = d.copy(schematic = d.schematic.addWire(pins.getValue("R1.2"), pins.getValue("R2.1")))
        if (label != null) d = d.copy(schematic = d.schematic.addLabel(pins.getValue("R1.2"), label))
        return DesignUseCases.syncLayout(d)
    }

    private fun triangulatedArea(pts: List<Point>) = Outlines.triangulate(pts).sumOf { (a, b, c) ->
        abs(Outlines.area(listOf(pts[a], pts[b], pts[c])))
    }

    // ---- outlines --------------------------------------------------------------------------------------------------

    @Test fun readyMadeShapesAreValidAndHaveTheRightArea() {
        assertEquals(60.0 * 40.0, abs(Outlines.area(Outlines.rectangle(60.0, 40.0))), 1e-9)
        val c = Outlines.circle(40.0)
        assertEquals(PI * 400, abs(Outlines.area(c)), PI * 400 * 0.01)
        val r = Outlines.rounded(60.0, 40.0, 5.0)
        assertTrue(abs(Outlines.area(r)) < 2400 && abs(Outlines.area(r)) > 2400 - 4 * 25 * 0.3 * 2)
        val l = Outlines.lShape(60.0, 40.0, 30.0, 20.0)
        assertEquals(2400.0 - 600.0, abs(Outlines.area(l)), 1e-9)
        listOf(c, r, l).forEach { assertNull(Outlines.problem(it)) }
    }

    @Test fun triangulationCoversConcaveAndRoundShapes() {
        for (shape in listOf(Outlines.lShape(60.0, 40.0, 30.0, 20.0), Outlines.circle(30.0), Outlines.rounded(40.0, 30.0, 6.0), Outlines.rectangle(10.0, 10.0).reversed())) {
            assertEquals(abs(Outlines.area(shape)), triangulatedArea(shape), 1e-6)
            assertEquals(shape.size - 2, Outlines.triangulate(shape).size)
        }
    }

    @Test fun badOutlinesAreRejected() {
        val bowtie = listOf(Point(0.0, 0.0), Point(20.0, 20.0), Point(20.0, 0.0), Point(0.0, 20.0))
        assertEquals("edges cross", Outlines.problem(bowtie))
        assertEquals("too small", Outlines.problem(Outlines.rectangle(3.0, 3.0)))
        assertEquals("needs at least 3 corners", Outlines.problem(listOf(Point(0.0, 0.0), Point(9.0, 9.0))))
        assertEquals("out of range", Outlines.problem(Outlines.rectangle(600.0, 40.0)))
        assertEquals("out of range", Outlines.problem(listOf(Point(-1.0, 0.0), Point(30.0, 0.0), Point(30.0, 30.0))))
    }

    @Test fun vertexEditing() {
        val sq = Outlines.rectangle(40.0, 30.0)
        assertEquals(2, Outlines.vertexAt(sq, Point(39.0, 29.0)))
        assertEquals(-1, Outlines.vertexAt(sq, Point(20.0, 15.0)))
        val added = Outlines.insertVertex(sq, Point(20.0, 0.5))
        assertEquals(5, added.size)
        assertEquals(20.0, added[1].x, 1e-9)
        assertEquals(0.0, added[1].y, 1e-9)
        assertEquals(added.size - 1, Outlines.removeVertex(added, 1).size)
        assertEquals(3, Outlines.removeVertex(Outlines.removeVertex(sq, 0), 0).size)
        assertEquals(3, Outlines.removeVertex(Outlines.removeVertex(Outlines.removeVertex(sq, 0), 0), 0).size)  // never below 3
        assertEquals(Point(5.0, 6.0), Outlines.moveVertex(sq, 0, Point(5.0, 6.0))[0])
    }

    @Test fun edgeDistanceIsSignedInsideAndOutside() {
        val sq = Outlines.rectangle(40.0, 30.0)
        assertEquals(5.0, Outlines.signedEdgeDistance(sq, Point(5.0, 15.0)), 1e-9)
        assertEquals(-3.0, Outlines.signedEdgeDistance(sq, Point(43.0, 15.0)), 1e-9)
        val l = Outlines.lShape(60.0, 40.0, 30.0, 20.0)
        assertTrue(Outlines.contains(l, Point(10.0, 30.0)))
        assertFalse(Outlines.contains(l, Point(50.0, 5.0)))
    }

    // ---- use cases ---------------------------------------------------------------------------------------------------

    @Test fun shapesSetSizeAndOutline() {
        val d = chain()
        val circle = RoutingUseCases.applyShape(d, BoardShape.CIRCLE, 50.0, 30.0).design
        assertEquals(50.0, circle.boardWidth, 1e-9); assertEquals(50.0, circle.boardHeight, 1e-9)
        assertTrue(circle.outline.size > 8)
        assertTrue(RoutingUseCases.applyShape(circle, BoardShape.RECTANGLE, 70.0, 45.0).design.outline.isEmpty())
        assertEquals(RoutingUseCases.BAD_SIZE, RoutingUseCases.applyShape(d, BoardShape.RECTANGLE, 5.0, 45.0).error)
        assertEquals(RoutingUseCases.BAD_SIZE, RoutingUseCases.applyShape(d, BoardShape.RECTANGLE, 70.0, Double.NaN).error)
    }

    @Test fun freeOutlineSetsExtent() {
        val d = chain()
        val r = RoutingUseCases.setOutline(d, Outlines.lShape(80.0, 50.0, 30.0, 20.0))
        assertTrue(r.ok)
        assertEquals(80.0, r.design.boardWidth, 1e-9); assertEquals(50.0, r.design.boardHeight, 1e-9)
        assertEquals(RoutingUseCases.BAD_OUTLINE, RoutingUseCases.setOutline(d, listOf(Point(0.0, 0.0), Point(10.0, 10.0), Point(10.0, 0.0), Point(0.0, 10.0))).error)
        assertEquals(RoutingUseCases.editableOutline(d).size, 4)
    }

    @Test fun edgeRuleFollowsThePolygon() {
        val pad = Pad("a", Point(50.0, 5.0), 1.5, "N", 0.0)
        val rect = Board(60.0, 40.0, pads = listOf(pad))
        assertTrue(DesignRuleChecker().check(rect).none { it.type == ViolationType.EDGE })
        val l = rect.copy(outline = Outlines.lShape(60.0, 40.0, 30.0, 20.0))       // (50,5) lies in the cut-out
        assertTrue(DesignRuleChecker().check(l).any { it.type == ViolationType.EDGE })
    }

    @Test fun autorouterStaysInsidePolygonBoard() {
        var d = chain()
        d = RoutingUseCases.applyShape(d, BoardShape.L_SHAPE, 60.0, 40.0).design
        d = DesignUseCases.moveFootprint(DesignUseCases.moveFootprint(d, "R1", Point(12.0, 30.0)), "R2", Point(42.0, 30.0))
        val r = DesignUseCases.autoroute(d)
        assertTrue(r.isComplete)
        assertTrue(r.board.traces.all { r.board.edgeDistance(it.segment.a) >= 0.0 && r.board.edgeDistance(it.segment.b) >= 0.0 })
        assertTrue(DesignRuleChecker().check(r.board).isEmpty())
    }

    // ---- gerber, scene, mesh ---------------------------------------------------------------------------------------

    @Test fun gerberOutlineFollowsThePolygon() {
        val c = Outlines.circle(30.0)
        val files = GerberExporter().export(Board(30.0, 30.0, outline = c), "t")
        assertEquals(c.size, Regex("D01\\*").findAll(files.getValue("t-Edge_Cuts.gm1")).count())
    }

    @Test fun pourRegionIsThePolygonWithEdgeMarginStroke() {
        val c = Outlines.circle(30.0)
        val board = Board(30.0, 30.0, outline = c, pours = listOf(Pour(1, "G")))
        val g = GerberExporter().export(board, "t").getValue("t-B_Cu.gbl")
        val region = g.substringAfter("G36*").substringBefore("G37*")
        assertEquals(c.size, Regex("D01\\*").findAll(region).count())
        val clear = g.substringAfter("%LPC*%").substringBefore("%LPD*%")
        assertEquals(c.size, Regex("D01\\*").findAll(clear).count())      // the margin stroke walks the whole outline
    }

    @Test fun floatingPourClearsEveryNet() {
        val pads = listOf(Pad("a", Point(10.0, 10.0), 1.5, "S", 0.8), Pad("b", Point(20.0, 10.0), 1.5, null, 0.8), Pad("c", Point(20.0, 20.0), 1.5, "G", 0.8))
        val board = Board(30.0, 30.0, pads = pads, pours = listOf(Pour(1, Pour.FLOATING)))
        val clear = GerberExporter().export(board, "t").getValue("t-B_Cu.gbl").substringAfter("%LPC*%").substringBefore("%LPD*%")
        assertEquals(3, Regex("D03\\*").findAll(clear).count())
        assertTrue(Pour(1, "").isFloating && Pour(1, "").clears("G") && Pour(1, "").clears(null))
        assertFalse(Pour(1, "G").clears("G"))
    }

    @Test fun floatingPourDoesNotConnectAnything() {
        var d = chain(th, "GND")
        d = RoutingUseCases.setPour(d, 1, Pour.FLOATING)
        val result = DesignUseCases.autoroute(d)
        assertTrue(result.board.traces.isNotEmpty())    // pads are still routed: the floating copper joins nothing
    }

    @Test fun setPourReplacesAndRemoves() {
        var d = chain(th, "GND")
        d = RoutingUseCases.setPour(d, 1, "GND")
        d = RoutingUseCases.setPour(d, 1, Pour.FLOATING)
        assertEquals(listOf(Pour(1, "")), d.pours)
        assertTrue(RoutingUseCases.setPour(d, 1, null).pours.isEmpty())
        assertTrue(RoutingUseCases.setPour(d.copy(copperLayers = 1), 0, "GND").pours.none { it.layer == 0 })
    }

    @Test fun sceneAndMeshesHandleOutlinesAndPours() {
        var d = chain(th, "GND")
        d = RoutingUseCases.applyShape(d, BoardShape.CIRCLE, 50.0, 50.0).design
        d = RoutingUseCases.setPour(d, 1, "GND")
        val routed = DesignUseCases.autoroute(d)
        val board = routed.board
        assertTrue(PcbScene.build(board, DesignUseCases.placements(d), PcbStyle(), "t").isNotEmpty())
        val meshes = MeshFactory.board(board)
        assertTrue(meshes.isNotEmpty())
        assertTrue(meshes.flatMap { it.data.toList() }.all { it.isFinite() })
        assertEquals(meshes.map { it.rgb }.distinct().size, meshes.size)          // one mesh per colour
        val minX = meshes.minOf { m -> (0 until m.vertexCount).minOf { m.data[it * 6] } }
        assertTrue(minX > -1f)
    }

    @Test fun traceColourReachesTheMeshes() {
        var d = chain()
        d = RoutingUseCases.setTraceColor(DesignUseCases.autoroute(d).let { r -> d.copy(traces = r.board.traces, vias = r.board.vias) }, 0xFF00FF)
        val board = DesignUseCases.board(d)
        assertTrue(MeshFactory.board(board).any { it.rgb == 0xFF00FF })
        val one = RoutingUseCases.styleTrace(d, 0, color = 0x00FFFF).design
        val meshes = MeshFactory.board(DesignUseCases.board(one))
        assertTrue(meshes.any { it.rgb == 0x00FFFF })
    }

    @Test fun contrastTraceSeparatesFromMask() {
        fun lum(c: Int) = 0.2126 * (c shr 16 and 255) + 0.7152 * (c shr 8 and 255) + 0.0722 * (c and 255)
        for (mask in listOf(0x12703E, 0x1B4F9C, 0x1E2023, 0xB3262E, 0x5A2A86, 0xE8E8E2, 0xDDAE00)) {
            assertTrue("$mask", abs(lum(MeshFactory.contrastTrace(mask)) - lum(mask)) > 45)
        }
    }

    // ---- trace style -------------------------------------------------------------------------------------------------

    private fun routed(): Design {
        val d = chain()
        val r = DesignUseCases.autoroute(d)
        return d.copy(traces = r.board.traces, vias = r.board.vias)
    }

    @Test fun styleTraceChangesOneOrWholeNet() {
        val d = routed()
        assertTrue(d.traces.size >= 1)
        val one = RoutingUseCases.styleTrace(d, 0, width = 0.4, color = 0xFFAA00)
        assertEquals(0.4, one.design.traces[0].width, 1e-9)
        assertEquals(0xFFAA00, one.design.traces[0].color)
        val net = d.traces[0].net
        val all = RoutingUseCases.styleTrace(d, 0, width = 0.5, wholeNet = true).design
        assertTrue(all.traces.filter { it.net == net }.all { it.width == 0.5 })
        assertNull(RoutingUseCases.styleTrace(one.design, 0, clearColor = true).design.traces[0].color)
        // out-of-range widths are ignored, bad index changes nothing
        assertEquals(d.traces[0].width, RoutingUseCases.styleTrace(d, 0, width = 99.0).design.traces[0].width, 1e-9)
        assertEquals(d, RoutingUseCases.styleTrace(d, 99, width = 0.3).design)
    }

    @Test fun traceAtFindsTheTrace() {
        val d = routed()
        val mid = d.traces[0].segment.let { Point((it.a.x + it.b.x) / 2, (it.a.y + it.b.y) / 2) }
        assertEquals(0, RoutingUseCases.traceAt(d, mid).let { d.traces.indexOf(d.traces[it]).let { _ -> it }.takeIf { i -> i >= 0 } ?: -1 }.coerceAtLeast(0))
        assertEquals(-1, RoutingUseCases.traceAt(d, Point(-50.0, -50.0)))
    }

    @Test fun wideningATraceWarnsAboutClearance() {
        val a = Trace(Segment(Point(5.0, 10.0), Point(25.0, 10.0)), 0.25, 0, "A")
        val b = Trace(Segment(Point(5.0, 11.0), Point(25.0, 11.0)), 0.25, 0, "B")
        val d = Design(traces = listOf(a, b), boardWidth = 40.0, boardHeight = 30.0)
        val r = RoutingUseCases.styleTrace(d, 0, width = 1.5)
        assertEquals("clearance", r.warning)
        assertNull(RoutingUseCases.styleTrace(d, 0, width = 0.3).warning)
    }

    // ---- file --------------------------------------------------------------------------------------------------------

    @Test fun newFieldsSurviveSaveAndLoad() {
        var d = routed()
        d = RoutingUseCases.applyShape(d, BoardShape.ROUNDED, 70.0, 45.0, 6.0).design
        d = RoutingUseCases.setTraceColor(d, 0xFFD700)
        d = RoutingUseCases.styleTrace(d, 0, color = 0x112233).design
        d = RoutingUseCases.setPour(d, 1, Pour.FLOATING)
        val back = ProjectCodec.decode(ProjectCodec.encode(d))
        assertEquals(d.outline.size, back.outline.size)
        assertEquals(d.outline[3].x, back.outline[3].x, 1e-9)
        assertEquals(0xFFD700, back.traceColor)
        assertEquals(0x112233, back.traces[0].color)
        assertEquals(listOf(Pour(1, "")), back.pours)
        assertEquals(70.0, back.boardWidth, 1e-9)
    }

    @Test fun oldProjectsStillLoad() {
        val old = "PCBPROJ\t1\nBOARD\t80.0\t60.0\t2\nTRACE\t1.0\t1.0\t5.0\t1.0\t0.25\t0\tN1\n"
        val d = ProjectCodec.decode(old)
        assertTrue(d.outline.isEmpty()); assertNull(d.traceColor); assertNull(d.traces[0].color)
    }

    @Test fun invalidStoredOutlineFallsBackToRectangle() {
        val bad = "PCBPROJ\t1\nBOARD\t80.0\t60.0\t2\t-\nOUTLINE\t0\t0\t20\t20\t20\t0\t0\t20\n"
        assertTrue(ProjectCodec.decode(bad).outline.isEmpty())
    }
}

class Round5LayoutTest {
    @Test fun newFootprintsLandInsideAPolygonBoard() {
        var s = Schematic()
        repeat(6) { s = s.addPart("resistor-1k-0805", "R", Point(it * 20.0, 0.0)) }
        val outline = Outlines.lShape(60.0, 40.0, 30.0, 20.0)
        val d = DesignUseCases.syncLayout(Design(s, boardWidth = 60.0, boardHeight = 40.0, outline = outline))
        assertEquals(6, d.layout.size)
        assertTrue(d.layout.values.all { Outlines.signedEdgeDistance(outline, it.at) >= 4.0 })
    }
}
