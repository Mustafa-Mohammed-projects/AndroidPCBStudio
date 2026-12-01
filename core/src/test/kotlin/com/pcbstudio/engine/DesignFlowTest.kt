package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.utils.ProjectCodec
import org.junit.Assert.*
import org.junit.Test

class DesignFlowTest {
    private fun twoResistors(): Design {
        val id = "resistor-1k-0805"
        val base = Design(Schematic().addPart(id, "R", Point(0.0, 0.0)).addPart(id, "R", Point(25.4, 0.0)),
            boardWidth = 40.0, boardHeight = 30.0)
        val pins = DesignUseCases.pinPositions(base)
        return DesignUseCases.syncLayout(base.copy(schematic = base.schematic.addWire(pins.getValue("R1.2"), pins.getValue("R2.1"))))
    }

    @Test fun schematicToRoutedBoard() {
        val result = DesignUseCases.autoroute(twoResistors())
        assertTrue(result.isComplete)
        assertTrue(result.board.traces.isNotEmpty())
        val found = DesignRuleChecker().check(result.board)
        assertTrue(found.toString(), found.isEmpty())
    }

    @Test fun movingFootprintClearsRouting() {
        val design = twoResistors()
        val routed = design.copy(traces = DesignUseCases.autoroute(design).board.traces)
        assertTrue(DesignUseCases.moveFootprint(routed, "R1", Point(5.0, 5.0)).traces.isEmpty())
    }

    @Test fun projectRoundTrip() {
        var design = twoResistors()
        design = design.copy(schematic = design.schematic.addLabel(Point(1.0, 2.0), "a\tb\\n\nc"),
            traces = DesignUseCases.autoroute(design).board.traces,
            vias = listOf(Via(Point(1.0, 1.0), 0.6, 0.3, "N1", 0, 1)))
        assertEquals(design, ProjectCodec.decode(ProjectCodec.encode(design)))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsForeignFile() { ProjectCodec.decode("hello") }

    @Test(expected = IllegalArgumentException::class) fun rejectsTruncatedRecord() { ProjectCodec.decode("PCBPROJ\t1\nPART\t1") }
}
