package com.pcbstudio.engine

import com.pcbstudio.domain.graphics.*
import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.drc.Ratsnest
import com.pcbstudio.engine.gerber.Placement
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.render2d.*
import com.pcbstudio.engine.schematic.Schematic
import org.junit.Assert.*
import org.junit.Test

class ResistorCodeTest {
    @Test fun parsesValues() {
        assertEquals(4700.0, ResistorCode.ohms("4.7k")!!, 1e-9)
        assertEquals(1e6, ResistorCode.ohms("1M")!!, 1e-9)
        assertNull(ResistorCode.ohms("100nF"))
    }

    @Test fun smdCodes() {
        assertEquals("103", ResistorCode.smd(10_000.0)); assertEquals("472", ResistorCode.smd(4_700.0))
        assertEquals("4R7", ResistorCode.smd(4.7)); assertEquals("100", ResistorCode.smd(10.0)); assertEquals("105", ResistorCode.smd(1e6))
    }

    @Test fun colourBands() {
        // 10k = brown, black, orange, gold
        assertEquals(listOf(ResistorCode.DIGITS[1], ResistorCode.DIGITS[0], ResistorCode.DIGITS[3], ResistorCode.GOLD), ResistorCode.bands(10_000.0))
    }
}

class SymbolTest {
    @Test fun pinsSitOnTheDefaultGrid() {
        for (c in ComponentLibrary.components()) for (p in c.symbol.pins) {
            for (v in listOf(p.offset.x, p.offset.y)) {
                val r = Math.abs(v / 2.54 - Math.round(v / 2.54))
                assertTrue("${c.id} pin ${p.number} at $v", r < 1e-6)
            }
        }
    }

    @Test fun resistorIsZigzagNotBox() {
        val shapes = ComponentLibrary.byId("resistor-10k-0805")!!.symbol.shapes
        assertTrue(shapes.any { it is PolyShape && !it.closed && it.points.size >= 8 })
        assertTrue(shapes.none { it is PolyShape && it.closed })
    }

    @Test fun transistorPinsByName() {
        val q = ComponentLibrary.byId("bc547-to-92")!!.symbol.pins.associateBy { it.name }
        assertTrue(q.getValue("C").offset.y < 0); assertTrue(q.getValue("E").offset.y > 0); assertTrue(q.getValue("B").offset.x < 0)
        assertEquals("1", q.getValue("C").number)
    }
}

class SchematicEditingTest {
    private fun design(): Design {
        var s = Schematic().addPart("resistor-1k-axial-10.16", "R", Point(0.0, 0.0)).addPart("resistor-1k-axial-10.16", "R", Point(30.48, 0.0))
        val d = Design(s)
        val pins = DesignUseCases.pinPositions(d)
        s = s.addRoute(pins.getValue("R1.2"), pins.getValue("R2.1"))
        return d.copy(schematic = s)
    }

    @Test fun routeIsOrthogonalWithElbow() {
        val s = Schematic().addRoute(Point(0.0, 0.0), Point(10.0, 5.0))
        assertEquals(2, s.wires.size)
        assertTrue(s.wires.all { it.segment.a.x == it.segment.b.x || it.segment.a.y == it.segment.b.y })
        assertEquals(1, s.wires.map { it.group }.distinct().size)
        assertEquals(0, s.delete(s.wires[0].id).wires.size)
        assertEquals(1, Schematic().addRoute(Point(0.0, 0.0), Point(10.0, 0.0)).wires.size)
    }

    @Test fun movingPartKeepsWiresConnectedAndOrthogonal() {
        val d = design()
        val moved = DesignUseCases.movePartWithWires(d, d.schematic.parts[0].id, Point(2.54, 7.62))
        val pins = DesignUseCases.pinPositions(moved)
        val nets = moved.schematic.nets(pins)
        assertTrue(nets.values.any { it.containsAll(listOf("R1.2", "R2.1")) })
        assertTrue(moved.schematic.wires.all { it.segment.a.x == it.segment.b.x || it.segment.a.y == it.segment.b.y })
    }

    @Test fun powerPortsJoinNetsByName() {
        var s = Schematic().addPart("resistor-1k-axial-10.16", "R", Point(0.0, 0.0)).addPart("resistor-1k-axial-10.16", "R", Point(0.0, 30.0))
            .addPart("power-gnd", "#PWR", Point(-20.0, 0.0)).addPart("power-gnd", "#PWR", Point(-20.0, 30.0))
        var d = Design(s)
        val pins = DesignUseCases.pinPositions(d)
        s = s.addWire(pins.getValue("R1.1"), Point(-20.0, 0.0)).addWire(pins.getValue("R2.1"), Point(-20.0, 30.0))
        d = d.copy(schematic = s)
        val nets = DesignUseCases.withPowerLabels(d).nets(DesignUseCases.pinPositions(d))
        assertEquals(setOf("R1.1", "R2.1"), nets["GND"]?.filter { it.startsWith("R") }?.toSet())
        assertTrue(DesignUseCases.placements(DesignUseCases.syncLayout(d)).none { it.ref.startsWith("#") })
    }

    @Test fun snapPrefersPins() {
        val d = design()
        val pin = DesignUseCases.pinPositions(d).getValue("R1.1")
        assertEquals(pin, DesignUseCases.snapToPinOrGrid(d, Point(pin.x + 0.5, pin.y - 0.4), com.pcbstudio.engine.schematic.GridSize.G254))
    }
}

class SceneTest {
    private val lookup = { id: String -> ComponentLibrary.byId(id) }

    @Test fun schematicSceneDrawsPartsLabelsAndWarnsOnOpenPins() {
        val s = Schematic().addPart("resistor-1k-0805", "R", Point(10.0, 10.0))
        val shapes = SchematicScene.build(s, lookup)
        assertTrue(shapes.any { it is TextShape && it.text == "R1" })
        assertEquals(2, shapes.count { it is CircleShape && it.stroke == Role.WARN })
        assertEquals(s.parts[0].id, SchematicScene.hit(s, Point(10.0, 10.5), lookup))
        assertNull(SchematicScene.hit(s, Point(80.0, 80.0), lookup))
    }

    @Test fun realisticBoardShowsSilkAndBodiesWhileLayoutDoesNot() {
        val r = ComponentLibrary.byId("resistor-10k-axial-10.16")!!
        val parts = listOf(Placement("R1", r, Point(20.0, 10.0)))
        val board = Board(40.0, 20.0, pads = BoardBuilder_pads(parts))
        val real = PcbScene.build(board, parts, PcbStyle(), "Demo")
        val layout = PcbScene.build(board, parts, PcbStyle(mode = ViewMode.LAYOUT), "Demo")
        assertTrue(real.any { it is TextShape && it.text == "Demo" })
        assertTrue(real.size > layout.size)
        // No schematic roles may leak into the board drawing.
        assertTrue(real.none { (it is PolyShape && it.stroke?.let(Role::isRole) == true) || (it is LineShape && Role.isRole(it.color)) })
    }

    @Test fun everyLibraryPartDrawsOnABoard() {
        val parts = ComponentLibrary.components().filter { it.isPhysical }.map { Placement("X", it, Point(50.0, 50.0)) }
        for (p in parts) {
            val with = PcbScene.build(Board(100.0, 100.0), listOf(p), PcbStyle()).size
            val without = PcbScene.build(Board(100.0, 100.0), listOf(p), PcbStyle(showComponents = false)).size
            assertTrue(p.component.id, with > without + 1)
        }
    }

    @Test fun ratsnestJoinsUnroutedPads() {
        val pads = listOf(Pad("a", Point(5.0, 5.0), 1.0, "N"), Pad("b", Point(15.0, 5.0), 1.0, "N"), Pad("c", Point(15.0, 15.0), 1.0, "N"))
        assertEquals(2, Ratsnest.compute(Board(30.0, 30.0, pads = pads)).size)
        val routed = Board(30.0, 30.0, pads = pads, traces = listOf(Trace(Segment(Point(5.0, 5.0), Point(15.0, 5.0)), 0.25, 0, "N")))
        assertEquals(1, Ratsnest.compute(routed).size)
    }

    @Test fun svgIsWellFormedAndEscaped() {
        val svg = SvgExporter.export(listOf(TextShape("a<b&\"", Point(1.0, 1.0), 2.0, Role.TEXT), LineShape(Point(0.0, 0.0), Point(1.0, 1.0), 0.2, Role.WIRE)),
            Bounds(0.0, 0.0, 10.0, 10.0), Palette.PAPER)
        javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream())
        assertTrue(svg.contains("a&lt;b&amp;&quot;"))
    }

    private fun BoardBuilder_pads(parts: List<Placement>) = com.pcbstudio.engine.pcb.BoardBuilder.pads(parts, emptyMap())
}
