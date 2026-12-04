package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.autorouter.Autorouter
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.drc.ViolationType
import com.pcbstudio.engine.gerber.*
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.pcb.BoardBuilder
import com.pcbstudio.engine.render3d.MeshFactory
import com.pcbstudio.engine.render3d.ModelExporter
import com.pcbstudio.engine.schematic.*
import com.pcbstudio.engine.spice.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp

private fun smd(id: String, x: Double, y: Double, net: String, layer: Int = 0) =
    Pad(id, Point(x, y), 1.0, net, layer = layer)

private fun th(id: String, x: Double, y: Double, net: String) = Pad(id, Point(x, y), 1.6, net, drill = 0.8)

private fun assertClean(board: Board) {
    val found = DesignRuleChecker().check(board)
    assertTrue(found.joinToString("\n"), found.isEmpty())
}

class AutorouterTest {
    @Test fun routesSimpleNetCleanly() {
        val result = Autorouter().route(Board(20.0, 10.0, pads = listOf(smd("a", 3.0, 5.0, "A"), smd("b", 17.0, 5.0, "A"))))
        assertTrue(result.isComplete)
        assertEquals(1, result.board.traces.size)
        assertClean(result.board)
    }

    @Test fun usesViasToCrossAWall() {
        val wall = Trace(Segment(Point(10.0, 0.5), Point(10.0, 9.5)), 0.5, 0, "WALL")
        val board = Board(20.0, 10.0, pads = listOf(smd("a", 3.0, 5.0, "A"), smd("b", 17.0, 5.0, "A")), traces = listOf(wall))
        val result = Autorouter().route(board)
        assertTrue(result.isComplete)
        assertTrue(result.board.vias.size >= 2)
        assertTrue(DesignRuleChecker().check(result.board).none { it.type == ViolationType.SHORT || it.type == ViolationType.CLEARANCE })
    }

    @Test fun routesSeveralCrossingNets() {
        val pads = listOf(th("a1", 3.0, 3.0, "A"), th("a2", 17.0, 13.0, "A"), th("b1", 3.0, 13.0, "B"),
            th("b2", 17.0, 3.0, "B"), th("c1", 10.0, 3.0, "C"), th("c2", 10.0, 13.0, "C"))
        val result = Autorouter().route(Board(20.0, 16.0, pads = pads))
        assertTrue(result.failed.toString(), result.isComplete)
        assertClean(result.board)
    }

    @Test fun reportsImpossibleNet() {
        val walls = (0..1).map { Trace(Segment(Point(10.0, 0.0), Point(10.0, 10.0)), 1.0, it, "WALL") }
        val board = Board(20.0, 10.0, pads = listOf(smd("a", 3.0, 5.0, "A"), smd("b", 17.0, 5.0, "A")), traces = walls)
        assertEquals(setOf("A"), Autorouter().route(board).failed)
    }

    @Test fun routes555CircuitFromLibrary() {
        val timer = ComponentLibrary.byId("ne555-dip-8")!!
        val resistor = ComponentLibrary.byId("resistor-10k-axial-10.16")!!
        val parts = listOf(Placement("U1", timer, Point(20.0, 20.0)), Placement("R1", resistor, Point(20.0, 8.0)),
            Placement("R2", resistor, Point(20.0, 32.0)))
        val nets = mapOf("VCC" to setOf("U1.8", "U1.4", "R1.1"), "DIS" to setOf("U1.7", "R1.2", "R2.1"),
            "THR" to setOf("U1.6", "U1.2", "R2.2"))
        val result = Autorouter().route(Board(40.0, 40.0, pads = BoardBuilder.pads(parts, nets)))
        assertTrue(result.failed.toString(), result.isComplete)
        assertClean(result.board)
    }
}

class DrcTest {
    private fun types(b: Board) = DesignRuleChecker().check(b).map { it.type }.toSet()

    @Test fun detectsShortAndClearance() {
        assertTrue(ViolationType.SHORT in types(Board(20.0, 20.0, pads = listOf(smd("a", 5.0, 5.0, "A"), smd("b", 5.5, 5.0, "B")))))
        assertTrue(ViolationType.CLEARANCE in types(Board(20.0, 20.0, pads = listOf(smd("a", 5.0, 5.0, "A"), smd("b", 6.1, 5.0, "B")))))
    }

    @Test fun oppositeLayersDoNotShort() {
        val b = Board(20.0, 20.0, pads = listOf(smd("a", 5.0, 5.0, "A"), smd("b", 5.0, 5.0, "B", 1)))
        assertFalse(ViolationType.SHORT in types(b))
    }

    @Test fun detectsManufacturingEdgeAndOpen() {
        val b = Board(20.0, 20.0, pads = listOf(smd("a", 0.2, 5.0, "A"), smd("b", 15.0, 5.0, "A")),
            traces = listOf(Trace(Segment(Point(5.0, 10.0), Point(8.0, 10.0)), 0.05, 0, "X")),
            vias = listOf(Via(Point(10.0, 15.0), 0.3, 0.1, "V", 0, 1)))
        assertTrue(types(b).containsAll(listOf(ViolationType.TRACE_WIDTH, ViolationType.DRILL,
            ViolationType.ANNULAR_RING, ViolationType.EDGE, ViolationType.UNCONNECTED)))
    }

    @Test fun viaTypes() {
        fun via(a: Int, b: Int) = Via(Point(0.0, 0.0), 0.6, 0.3, "A", a, b).type(4)
        assertEquals(ViaType.THROUGH, via(0, 3)); assertEquals(ViaType.BLIND, via(0, 1)); assertEquals(ViaType.BURIED, via(1, 2))
    }
}

class GerberTest {
    private val board = Board(30.0, 20.0, copperLayers = 4,
        pads = listOf(th("p", 5.0, 5.0, "A"), smd("s", 15.0, 5.0, "A")),
        traces = listOf(Trace(Segment(Point(5.0, 5.0), Point(15.0, 5.0)), 0.25, 0, "A")),
        vias = listOf(Via(Point(20.0, 10.0), 0.6, 0.3, "B", 0, 3), Via(Point(22.0, 10.0), 0.6, 0.3, "B", 0, 1)))

    @Test fun producesAllFiles() {
        val files = GerberExporter().export(board, "t")
        assertEquals(setOf("t-F_Cu.gtl", "t-In1_Cu.g1", "t-In2_Cu.g2", "t-B_Cu.gbl", "t-F_Mask.gts",
            "t-B_Mask.gbs", "t-F_Paste.gtp", "t-B_Paste.gbp", "t-F_Silk.gto", "t-B_Silk.gbo", "t-Edge_Cuts.gm1", "t-stackup.txt", "t-PTH.drl", "t-via-L1-L2.drl"), files.keys)
    }

    @Test fun copperSyntaxAndCoordinates() {
        val top = GerberExporter().export(board, "t").getValue("t-F_Cu.gtl")
        assertTrue(top.contains("%FSLAX46Y46*%"))
        assertTrue(top.contains("X5000000Y5000000D02*"))
        assertTrue(top.contains("X15000000Y5000000D01*"))
        assertTrue(top.trimEnd().endsWith("M02*"))
    }

    @Test fun drillListsTools() {
        val drill = GerberExporter().export(board, "t").getValue("t-PTH.drl")
        assertTrue(drill.contains("T1C0.300000")); assertTrue(drill.contains("T2C0.800000"))
        assertTrue(drill.contains("X5.000Y5.000"))
    }

    @Test fun bomGroupsAndNeutralisesFormulas() {
        val r = ComponentLibrary.byId("resistor-10k-0805")!!
        val bom = AssemblyExporter.bom(listOf(Placement("R1", r, Point(1.0, 1.0)), Placement("R2", r, Point(2.0, 1.0))))
        assertTrue(bom.contains("2,R1 R2,Resistor 10k (0805)"))
        val pnp = AssemblyExporter.pickAndPlace(listOf(Placement("=X", r, Point(1.0, 2.0), 1, true)))
        assertTrue(pnp.contains("'=X,")); assertTrue(pnp.contains("1.000,2.000,90,bottom"))
    }
}

class SpiceTest {
    @Test fun voltageDivider() {
        val v = SpiceSimulator(listOf(Element.VoltageSource("in", "0") { 10.0 },
            Element.Resistor("in", "out", 1000.0), Element.Resistor("out", "0", 1000.0))).dcOperatingPoint()
        assertEquals(5.0, v.getValue("out"), 1e-9)
    }

    @Test fun rcChargeMatchesTheory() {
        val samples = SpiceSimulator(listOf(Element.VoltageSource("in", "0") { 5.0 },
            Element.Resistor("in", "out", 1000.0), Element.Capacitor("out", "0", 1e-6))).transient(1e-3, 1e-6)
        assertEquals(5.0 * (1 - exp(-1.0)), samples.last().volts.getValue("out"), 0.01)
    }

    @Test fun rlRisesToSupply() {
        val samples = SpiceSimulator(listOf(Element.VoltageSource("in", "0") { 5.0 },
            Element.Inductor("in", "out", 1e-3), Element.Resistor("out", "0", 100.0))).transient(100e-6, 1e-7)
        assertEquals(5.0, samples.last().volts.getValue("out"), 0.01)
    }

    @Test fun diodeForwardDrop() {
        val v = SpiceSimulator(listOf(Element.VoltageSource("in", "0") { 5.0 },
            Element.Resistor("in", "a", 1000.0), Element.Diode("a", "0"))).dcOperatingPoint()
        assertTrue(v.getValue("a") in 0.55..0.80)
    }

    @Test(expected = SimulationException::class) fun floatingNodeFails() {
        SpiceSimulator(listOf(Element.CurrentSource("a", "b", 1.0))).dcOperatingPoint()
    }

    @Test fun gatesAndLatch() {
        val xor = LogicSimulator(listOf(Gate(GateType.XOR, listOf("a", "b"), "y")))
        assertEquals(true, xor.settle(mapOf("a" to true, "b" to false))["y"])
        val latch = LogicSimulator(listOf(Gate(GateType.NOR, listOf("r", "nq"), "q"), Gate(GateType.NOR, listOf("s", "q"), "nq")))
        latch.settle(mapOf("s" to true, "r" to false))
        assertEquals(true, latch.settle(mapOf("s" to false))["q"])
    }

    @Test(expected = SimulationException::class) fun oscillatorReported() {
        LogicSimulator(listOf(Gate(GateType.NOT, listOf("a"), "a"))).settle(emptyMap())
    }
}

class SchematicTest {
    @Test fun gridSnap() {
        val p = snap(Point(2.6, 1.2), GridSize.G127)
        assertEquals(2.54, p.x, 1e-9); assertEquals(1.27, p.y, 1e-9)
    }

    @Test fun historyKeepsFiftySteps() {
        val h = History(0)
        (1..60).forEach { h.push(it) }
        repeat(100) { h.undo() }
        assertEquals(10, h.present)
        assertEquals(11, h.redo())
        h.push(99)
        assertFalse(h.canRedo)
    }

    @Test fun editsAndReferences() {
        var s = Schematic().addPart("x", "R", Point(0.0, 0.0)).addPart("x", "R", Point(5.0, 0.0))
        assertEquals(listOf("R1", "R2"), s.parts.map { it.ref })
        s = s.rotatePart(s.parts[0].id).delete(s.parts[1].id)
        assertEquals(1, s.parts.size); assertEquals(1, s.parts[0].rotation)
    }

    @Test fun netsJunctionsAndCrossings() {
        val s = Schematic().addWire(Point(0.0, 0.0), Point(10.0, 0.0)).addWire(Point(5.0, 0.0), Point(5.0, 5.0))
            .addWire(Point(8.0, -5.0), Point(8.0, 5.0)).addLabel(Point(0.0, 0.0), "VCC")
        val nets = s.nets(mapOf("A" to Point(10.0, 0.0), "B" to Point(5.0, 5.0), "C" to Point(8.0, 5.0)))
        assertEquals(setOf("A", "B"), nets["VCC"])
        assertEquals(2, nets.size)
        assertEquals(setOf(Point(5.0, 0.0)), s.junctions())
    }
}

class LibraryAndModelTest {
    @Test fun hasOverTwoHundredCompleteUniqueParts() {
        val all = ComponentLibrary.components()
        assertTrue("only ${all.size}", all.size >= 300)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(Category.values().toSet(), all.map { it.category }.toSet())
        all.filter { it.isPhysical }.forEach { c ->
            // Symbols may omit unused pins (offset nulls, NC) but never invent pins.
            val pads = c.footprint.pads.map { it.number }.toSet()
            assertTrue(c.id, c.symbol.pins.isNotEmpty() && c.symbol.pins.all { it.number in pads })
            assertTrue(c.datasheetUrl.startsWith("https://"))
            assertTrue(MeshFactory.component(c).all { it.vertexCount > 0 })
        }
        all.filter { !it.isPhysical }.forEach {
            if (it.powerNet != null) assertEquals(it.id, 1, it.symbol.pins.size)
            else { assertEquals(it.id, 2, it.symbol.pins.size); assertNotNull(it.spiceModel) }
        }
    }

    @Test fun searchFilters() {
        assertTrue(ComponentLibrary.search("555").isNotEmpty())
        assertTrue(ComponentLibrary.search("", Category.CRYSTAL).all { it.category == Category.CRYSTAL })
    }

    @Test fun glbStlObjAreWellFormed() {
        val meshes = MeshFactory.component(ComponentLibrary.byId("ne555-dip-8")!!)
        val glb = ModelExporter.glb(meshes)
        val header = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, header.int); assertEquals(2, header.int); assertEquals(glb.size, header.int)
        val triangles = meshes.sumOf { it.vertexCount / 3 }
        assertEquals(84 + 50 * triangles, ModelExporter.stl(meshes).size)
        assertEquals(triangles, ModelExporter.obj(meshes).lines().count { it.startsWith("f ") })
    }
}
