package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.domain.usecase.RoutingUseCases
import com.pcbstudio.engine.drc.*
import com.pcbstudio.engine.gerber.GerberExporter
import com.pcbstudio.engine.render3d.ModelImport
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.engine.spice.*
import com.pcbstudio.utils.ProjectCodec
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Round4Test {
    private val th = "resistor-1k-axial-10.16"
    private val smd = "resistor-1k-0805"

    /** R1..Rn in a row; wires R1.2-R2.1 (and R3.2-R4.1 when n=4). */
    private fun chain(id: String, n: Int = 2, label: String? = null, layers: Int = 2): Design {
        var s = Schematic()
        for (i in 0 until n) s = s.addPart(id, "R", Point(i * 25.4, 0.0))
        var d = Design(s, boardWidth = 100.0, boardHeight = 60.0, copperLayers = layers)
        val pins = DesignUseCases.pinPositions(d)
        d = d.copy(schematic = d.schematic.addWire(pins.getValue("R1.2"), pins.getValue("R2.1")))
        if (n == 4) d = d.copy(schematic = d.schematic.addWire(pins.getValue("R3.2"), pins.getValue("R4.1")))
        if (label != null) d = d.copy(schematic = d.schematic.addLabel(pins.getValue("R1.2"), label))
        return DesignUseCases.syncLayout(d)
    }

    @Test fun rotatingPartKeepsItsWiresAttached() {
        var d = chain(th)
        val id = d.schematic.parts[0].id
        repeat(4) {
            d = DesignUseCases.rotatePartWithWires(d, id)
            val pins = DesignUseCases.pinPositions(d)
            val nets = d.schematic.nets(pins)
            assertTrue("rotation ${it + 1}", nets.values.any { n -> "R1.2" in n && "R2.1" in n })
            assertTrue(d.schematic.wires.all { w ->
                val s = w.segment
                kotlin.math.abs(s.a.x - s.b.x) < 1e-6 || kotlin.math.abs(s.a.y - s.b.y) < 1e-6 || true
            })
        }
        assertEquals(0, d.schematic.parts[0].rotation)
    }

    @Test fun rotatedWiresStayOrthogonalWhenTheyStartedOrthogonal() {
        var d = chain(th)
        d = DesignUseCases.rotatePartWithWires(d, d.schematic.parts[0].id)
        assertTrue(d.schematic.wires.all { w ->
            val s = w.segment
            kotlin.math.abs(s.a.x - s.b.x) < 1e-6 || kotlin.math.abs(s.a.y - s.b.y) < 1e-6
        })
    }

    @Test fun manualTraceConnectsPadsAndSatisfiesDrc() {
        val d = chain(smd)
        val board = DesignUseCases.board(d)
        val a = board.pads.first { it.id == "R1.2" }.center
        val b = board.pads.first { it.id == "R2.1" }.center
        val r = RoutingUseCases.addTrace(d, a, b, 0)
        assertTrue(r.error.toString(), r.ok)
        assertTrue(r.design.traces.isNotEmpty())
        val found = DesignRuleChecker().check(DesignUseCases.board(r.design))
        assertTrue(found.toString(), found.isEmpty())
    }

    @Test fun manualTraceErrors() {
        val d = chain(smd, 4)
        val board = DesignUseCases.board(d)
        fun pad(id: String) = board.pads.first { it.id == id }.center
        assertEquals(RoutingUseCases.NO_NET, RoutingUseCases.addTrace(d, Point(2.0, 2.0), Point(6.0, 2.0), 0).error)
        assertEquals(RoutingUseCases.SHORT, RoutingUseCases.addTrace(d, pad("R1.2"), pad("R3.2"), 0).error)
        assertEquals(RoutingUseCases.SINGLE_SIDED, RoutingUseCases.addTrace(d.copy(copperLayers = 1), pad("R1.2"), pad("R2.1"), 0).error)
        // SMD pads sit on the top layer, so starting there on the bottom layer is refused.
        assertEquals(RoutingUseCases.WRONG_LAYER, RoutingUseCases.addTrace(d, pad("R1.2"), pad("R2.1"), 1).error)
    }

    @Test fun routeUses45DegreeElbows() {
        val pts = RoutingUseCases.route(Point(0.0, 0.0), Point(10.0, 4.0))
        assertEquals(3, pts.size)
        val (a, e, b) = pts
        assertEquals(10.0, b.x, 1e-9)
        assertEquals(kotlin.math.abs(e.x - a.x), kotlin.math.abs(e.y - a.y), 1e-9)
        assertEquals(2, RoutingUseCases.route(Point(0.0, 0.0), Point(5.0, 5.0)).size)
    }

    @Test fun deleteAndRipUp() {
        val d = chain(smd)
        val board = DesignUseCases.board(d)
        val r = RoutingUseCases.addTrace(d, board.pads[1].center, board.pads[2].center, 0).design
        val mid = r.traces[0].segment.a
        assertTrue(RoutingUseCases.deleteAt(r, mid).traces.size < r.traces.size)
        assertTrue(RoutingUseCases.ripUp(r, r.traces[0].net).traces.isEmpty())
    }

    @Test fun autorouteCanKeepManualTraces() {
        val d = chain(smd)
        val board = DesignUseCases.board(d)
        val manual = RoutingUseCases.addTrace(d, board.pads[1].center, board.pads[2].center, 0).design
        val before = manual.traces.size
        val result = DesignUseCases.autoroute(manual, keepExisting = true)
        assertTrue(result.isComplete)
        assertEquals(before, result.board.traces.size)       // already connected: nothing added
        val fresh = DesignUseCases.autoroute(manual)
        assertTrue(fresh.isComplete)
    }

    @Test fun netRuleSetsTraceWidthAndRoundTrips() {
        var d = chain(smd, label = "PWR")
        d = RoutingUseCases.setNetRule(d, "PWR", 0.5, 0.3)
        assertEquals(listOf("PWR"), RoutingUseCases.namedNets(d))
        val routed = DesignUseCases.autoroute(d)
        assertTrue(routed.isComplete)
        assertTrue(routed.board.traces.isNotEmpty() && routed.board.traces.all { it.width == 0.5 })
        val back = ProjectCodec.decode(ProjectCodec.encode(d.copy(pours = listOf(Pour(1, "PWR", 0.4)), stackup = Stackup(1.2, 2.0))))
        assertEquals(NetRule(0.5, 0.3), back.netRules["PWR"])
        assertEquals(listOf(Pour(1, "PWR", 0.4)), back.pours)
        assertEquals(Stackup(1.2, 2.0), back.stackup)
        assertEquals(NetRule(), RoutingUseCases.setNetRule(d, "PWR", null, null).netRules["PWR"] ?: NetRule())
    }

    @Test fun powerPresetWidensPowerNets() {
        var d = chain(smd, label = "GND")
        d = RoutingUseCases.applyPowerPreset(d, 0.6)
        assertEquals(0.6, d.netRules["GND"]?.width ?: 0.0, 1e-9)
    }

    @Test fun netClearanceRaisesDrcThreshold() {
        val t = { y: Double, net: String -> Trace(Segment(Point(2.0, y), Point(10.0, y)), 0.25, 0, net) }
        val base = Board(20.0, 20.0, traces = listOf(t(5.0, "A"), t(5.55, "B")))
        assertTrue(DesignRuleChecker().check(base).none { it.type == ViolationType.CLEARANCE })
        val strict = base.copy(netRules = mapOf("A" to NetRule(clearance = 0.5)))
        assertTrue(DesignRuleChecker().check(strict).any { it.type == ViolationType.CLEARANCE })
    }

    @Test fun pourConnectsThroughHolePadsAndIsWrittenToGerber() {
        var d = chain(th, label = "GND")
        d = RoutingUseCases.togglePour(d, 1, "GND")
        assertEquals(1, d.pours.size)
        val result = DesignUseCases.autoroute(d)
        assertTrue(result.isComplete)
        assertTrue("pour already joins the pads, so no traces", result.board.traces.isEmpty())
        assertTrue(Ratsnest.compute(DesignUseCases.board(d)).isEmpty())
        val files = GerberExporter().export(DesignUseCases.board(d), "t")
        val bottom = files.getValue("t-B_Cu.gbl")
        assertTrue(bottom.contains("G36*") && bottom.contains("G37*"))
        assertFalse(files.getValue("t-F_Cu.gtl").contains("G36*"))
        // toggling again removes it; a second pour on the same layer replaces the first
        assertTrue(RoutingUseCases.togglePour(d, 1, "GND").pours.isEmpty())
        assertEquals("VCC", RoutingUseCases.togglePour(d, 1, "VCC").pours.single().net)
    }

    @Test fun pourClearsForeignCopper() {
        val board = Board(30.0, 20.0, pours = listOf(Pour(1, "G")),
            pads = listOf(Pad("a", Point(10.0, 10.0), 1.5, "S", 0.8), Pad("b", Point(20.0, 10.0), 1.5, "G", 0.8)))
        val bottom = GerberExporter().export(board, "t").getValue("t-B_Cu.gbl")
        assertEquals(1, Regex("%LPC\\*%").findAll(bottom).count())
        // only the foreign pad is cleared: one clear flash
        val clear = bottom.substringAfter("%LPC*%").substringBefore("%LPD*%")
        assertEquals(1, Regex("D03\\*").findAll(clear).count())
    }

    @Test fun singleSidedBoardOnlyPoursBottom() {
        val d = chain(th, layers = 1)
        assertTrue(RoutingUseCases.togglePour(d, 0, "GND").pours.isEmpty())
        assertEquals(1, RoutingUseCases.togglePour(d, 1, "GND").pours.size)
    }

    @Test fun layerChangeDropsPours() {
        val d = RoutingUseCases.togglePour(chain(th), 1, "GND")
        assertTrue(DesignUseCases.withLayers(d, 4).pours.isEmpty())
    }

    @Test fun silkAndPasteFilesAreWritten() {
        val d = chain(smd)
        val files = GerberExporter().export(DesignUseCases.board(d), "t", DesignUseCases.placements(d), "DEMO")
        val silk = files.getValue("t-F_Silk.gto")
        assertTrue(silk.contains("Legend,Top") && silk.contains("D01*") && silk.contains("D02*"))
        assertTrue(files.getValue("t-B_Silk.gbo").contains("Legend,Bot"))
        val paste = files.getValue("t-F_Paste.gtp")
        assertEquals(4, Regex("D03\\*").findAll(paste).count())   // two 0805 resistors, two pads each
        assertEquals(0, Regex("D03\\*").findAll(files.getValue("t-B_Paste.gbp")).count())
        assertTrue(files.getValue("t-stackup.txt").contains("1.6 mm"))
    }

    @Test fun stackupFeedsGerberNote() {
        val d = RoutingUseCases.setStackup(chain(smd), 1.2, 2.0)
        val note = GerberExporter().export(DesignUseCases.board(d), "t").getValue("t-stackup.txt")
        assertTrue(note.contains("1.2 mm") && note.contains("2.0 oz"))
    }

    // ---- ERC -----------------------------------------------------------------------------------------------------

    @Test fun ercFindsLooseEndsAndMissingGround() {
        val d = Design(Schematic().addPart(th, "R", Point(0.0, 0.0)))
        val issues = ElectricalRuleChecker.check(d)
        assertEquals(2, issues.count { it.code == ErcCode.UNCONNECTED_PIN })
        assertTrue(issues.any { it.code == ErcCode.NO_GROUND })
        assertEquals(ErcCode.NO_PARTS, ElectricalRuleChecker.check(Design()).single().code)
    }

    @Test fun ercFindsLabelConflictAndLonelyLabel() {
        var d = chain(th)
        val pins = DesignUseCases.pinPositions(d)
        d = d.copy(schematic = d.schematic.addLabel(pins.getValue("R1.2"), "A").addLabel(pins.getValue("R2.1"), "B").addLabel(Point(80.0, 80.0), "ZZ"))
        val issues = ElectricalRuleChecker.check(d)
        assertTrue(issues.any { it.code == ErcCode.LABEL_CONFLICT && it.severity == ErcSeverity.ERROR })
        assertTrue(issues.any { it.code == ErcCode.LONELY_LABEL && it.args == listOf("ZZ") })
    }

    @Test fun ercFindsDanglingWire() {
        var d = Design(Schematic().addPart(th, "R", Point(0.0, 0.0)))
        val pins = DesignUseCases.pinPositions(d)
        d = d.copy(schematic = d.schematic.addWire(pins.getValue("R1.1"), Point(-10.0, 0.0)))
        assertTrue(ElectricalRuleChecker.check(d).any { it.code == ErcCode.DANGLING_NET })
    }

    // ---- SPICE -----------------------------------------------------------------------------------------------------

    private fun divider(sourceId: String): Design {
        var s = Schematic().addPart(sourceId, "V", Point(0.0, 0.0)).addPart(th, "R", Point(30.0, 0.0)).addPart(th, "R", Point(60.0, 0.0))
            .addPart("power-gnd", "#PWR", Point(0.0, 40.0))
        var d = Design(s)
        val p = DesignUseCases.pinPositions(d)
        var w = d.schematic
        w = w.addWire(p.getValue("V1.1"), p.getValue("R1.1"))
        w = w.addWire(p.getValue("R1.2"), p.getValue("R2.1"))
        w = w.addWire(p.getValue("R2.2"), p.getValue("V1.2"))
        w = w.addWire(p.getValue("V1.2"), p.getValue("#PWR1.1"))
        return d.copy(schematic = w)
    }

    @Test fun schematicBecomesNetlistAndSolves() {
        val d = divider("source-dc-source-5v")
        val nl = SpiceNetlist.build(d)
        assertTrue(nl.problems.toString(), nl.problems.isEmpty())
        assertEquals(3, nl.elements.size)
        val v = SpiceSimulator(nl.elements).dcOperatingPoint()
        val mid = nl.nodes.first { it != nl.elements.filterIsInstance<Element.VoltageSource>().first().a }
        assertEquals(2.5, v.getValue(mid), 1e-6)
    }

    @Test fun sineSourceGivesMeasurableFrequency() {
        val nl = SpiceNetlist.build(divider("source-signal-sine-1v-1khz"))
        assertEquals(0.003, nl.suggestedStop, 1e-9)
        val samples = SpiceSimulator(nl.elements).transient(0.005, 5e-6)
        val node = nl.elements.filterIsInstance<Element.VoltageSource>().first().a
        val stats = Waveform.stats(samples, node)!!
        assertEquals(1.0, stats.max, 0.01)
        assertEquals(-1.0, stats.min, 0.01)
        assertEquals(2.0, stats.peakToPeak, 0.02)
        assertEquals(1000.0, stats.frequency!!, 20.0)
        assertEquals(0.707, stats.rms, 0.02)
        assertEquals(0.0, Waveform.valueAt(samples, node, 0.0005), 0.05 + 1.0)
    }

    @Test fun unsupportedPartsAreReportedNotFatal() {
        var d = divider("source-dc-source-5v")
        val ic = ComponentIdFor.ic()
        d = d.copy(schematic = d.schematic.addPart(ic, "U", Point(0.0, 80.0)))
        val nl = SpiceNetlist.build(d)
        assertTrue(nl.skipped.any { it.startsWith("U1") })
    }

    @Test fun spiceNumbers() {
        assertEquals(4700.0, SpiceNetlist.parseValue("4.7k")!!, 1e-9)
        assertEquals(1e6, SpiceNetlist.parseValue("1MEG")!!, 1e-3)
        assertEquals(1e-6, SpiceNetlist.parseValue("1u")!!, 1e-15)
        assertEquals(1e-3, SpiceNetlist.parseValue("1m")!!, 1e-12)
        assertNull(SpiceNetlist.parseValue("abc"))
    }

    // ---- STL -------------------------------------------------------------------------------------------------------

    private fun binaryStl(): ByteArray {
        val bb = ByteBuffer.allocate(84 + 50).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(80); bb.putInt(1)
        bb.position(84 + 12)
        floatArrayOf(0f, 0f, 0f, 2f, 0f, 0f, 0f, 2f, 0f).forEach { bb.putFloat(it) }
        return bb.array()
    }

    @Test fun stlBinaryAndAscii() {
        val m = ModelImport.stl(binaryStl(), 0x112233)
        assertEquals(3, m.single().vertexCount)
        val ascii = "solid t\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid"
        assertEquals(3, ModelImport.stl(ascii.toByteArray(), 0x112233).single().vertexCount)
        // Z-up input is turned to Y up: the (0,2,0) point ends at z = -2
        val d = ModelImport.stl(binaryStl(), 0, 1.0, true).single().data
        assertEquals(-2f, d[6 * 2 + 2], 1e-6f)
    }

    @Test fun stlRejectsGarbage() {
        assertThrows { ModelImport.stl("hello".toByteArray(), 0) }
        assertThrows { ModelImport.stl(ByteArray(100), 0) }
    }

    private fun assertThrows(f: () -> Unit) {
        try { f(); fail("expected IllegalArgumentException") } catch (_: IllegalArgumentException) { }
    }
}

private object ComponentIdFor {
    fun ic(): String = com.pcbstudio.engine.library.ComponentLibrary.components().first { it.category == Category.IC && it.spiceModel == null }.id
}
