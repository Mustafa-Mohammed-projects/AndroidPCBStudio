package com.pcbstudio.engine

import com.pcbstudio.domain.graphics.LineShape
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.Point
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.render2d.SchematicScene
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.utils.ProjectCodec
import org.junit.Assert.*
import org.junit.Test

class WireStyleAndRenameTest {
    private val res = "resistor-1k-axial-10.16"

    @Test fun wireStyleAppliesToWholeRouteAndSurvivesCodecAndMove() {
        var s = Schematic().addRoute(Point(0.0, 0.0), Point(10.0, 5.0))
        val id = s.wires[0].id
        s = s.styleWire(id, 0xFFFF0000.toInt(), 0.6)
        assertTrue(s.wires.all { it.color == 0xFFFF0000.toInt() && it.width == 0.6 })
        val scene = SchematicScene.build(s, ComponentLibrary::byId)
        assertTrue(scene.filterIsInstance<LineShape>().any { it.width == 0.6 && it.color == 0xFFFF0000.toInt() })
        val back = ProjectCodec.decode(ProjectCodec.encode(Design(s)))
        assertEquals(s.wires, back.schematic.wires)
    }

    @Test fun movedPartKeepsWireStyle() {
        var d = Design(Schematic().addPart(res, "R", Point(0.0, 0.0)))
        val pin = DesignUseCases.pinPositions(d).getValue("R1.2")
        d = d.copy(schematic = d.schematic.addRoute(pin, Point(30.0, 20.0), color = 0xFF00FF00.toInt(), width = 0.5))
        d = DesignUseCases.movePartWithWires(d, d.schematic.parts[0].id, Point(0.0, 10.0))
        assertTrue(d.schematic.wires.size >= 2)
        assertTrue(d.schematic.wires.all { it.color == 0xFF00FF00.toInt() && it.width == 0.5 })
    }

    @Test fun renamePartMovesLayoutAndValidates() {
        var d = DesignUseCases.syncLayout(Design(Schematic().addPart(res, "R", Point(0.0, 0.0)).addPart(res, "R", Point(30.0, 0.0))))
        val id = d.schematic.parts[0].id
        assertNull(DesignUseCases.renamePart(d, id, "R2"))      // duplicate
        assertNull(DesignUseCases.renamePart(d, id, "a b"))     // spaces
        assertNull(DesignUseCases.renamePart(d, id, "#X"))      // reserved
        assertNull(DesignUseCases.renamePart(d, id, ""))
        val r = DesignUseCases.renamePart(d, id, "MCU1")!!
        assertEquals("MCU1", r.schematic.parts[0].ref)
        assertTrue("MCU1" in r.layout && "R1" !in r.layout)
        assertEquals(setOf("MCU1", "R2"), DesignUseCases.placements(r).map { it.ref }.toSet())
    }

    @Test fun noteIsStoredAndRoundTrips() {
        var s = Schematic().addPart(res, "R", Point(0.0, 0.0))
        s = s.setNote(s.parts[0].id, "pull-up\tfor SDA")
        val back = ProjectCodec.decode(ProjectCodec.encode(Design(s)))
        assertEquals("pull-up\tfor SDA", back.schematic.parts[0].note)
    }
}

class LayerTest {
    private fun design(layers: Int): Design {
        val id = "resistor-1k-axial-10.16"
        var d = Design(Schematic().addPart(id, "R", Point(0.0, 0.0)).addPart(id, "R", Point(25.4, 0.0)), copperLayers = layers)
        val pins = DesignUseCases.pinPositions(d)
        d = d.copy(schematic = d.schematic.addWire(pins.getValue("R1.2"), pins.getValue("R2.1")))
        return DesignUseCases.syncLayout(d)
    }

    @Test fun layerChoicesAreOneTwoFour() {
        assertEquals(listOf(1, 2, 4), Design.LAYER_CHOICES)
        assertEquals(2, DesignUseCases.withLayers(Design(), 3).copperLayers)
        assertEquals(4, DesignUseCases.withLayers(Design(), 4).copperLayers)
    }

    @Test fun boardLayerCounts() {
        assertEquals(2, DesignUseCases.board(design(1)).copperLayers)
        assertTrue(DesignUseCases.board(design(1)).singleSided)
        assertEquals(4, DesignUseCases.board(design(4)).copperLayers)
    }

    @Test fun singleSidedRoutesOnlyOnBottomWithoutVias() {
        val r = DesignUseCases.autoroute(design(1))
        assertTrue(r.isComplete)
        assertTrue(r.board.traces.isNotEmpty() && r.board.traces.all { it.layer == 1 })
        assertTrue(r.board.vias.isEmpty())
    }

    @Test fun fourLayerRoutes() {
        val r = DesignUseCases.autoroute(design(4))
        assertTrue(r.isComplete)
        assertTrue(r.board.traces.all { it.layer in 0..3 })
    }

    @Test fun layersRoundTrip() {
        assertEquals(4, ProjectCodec.decode(ProjectCodec.encode(design(4))).copperLayers)
        assertEquals(1, ProjectCodec.decode(ProjectCodec.encode(design(1))).copperLayers)
    }
}
