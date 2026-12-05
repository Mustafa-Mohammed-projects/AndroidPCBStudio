package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.engine.export.Bom
import com.pcbstudio.engine.export.FabPack
import com.pcbstudio.engine.export.Supplier
import com.pcbstudio.engine.gerber.Placement
import com.pcbstudio.engine.library.*
import com.pcbstudio.engine.render3d.StepImport
import com.pcbstudio.utils.ProjectCodec
import org.junit.Assert.*
import org.junit.Test
import java.util.zip.ZipInputStream

class Round7Test {
    private val kicadMod = """
(footprint "R_0603_1608Metric" (version 20221018) (generator pcbnew)
  (layer "F.Cu")
  (fp_rect (start -1.5 -0.8) (end 1.5 0.8) (layer "F.CrtYd") (width 0.05))
  (pad "1" smd roundrect (at -0.825 0) (size 0.8 0.95) (layers "F.Cu" "F.Paste" "F.Mask"))
  (pad "2" smd roundrect (at 0.825 0) (size 0.8 0.95) (layers "F.Cu" "F.Paste" "F.Mask"))
  (pad "" np_thru_hole circle (at 0 3) (size 1 1) (drill 1) (layers "*.Cu"))
)"""

    private val kicadSym = """
(kicad_symbol_lib (version 20211014) (generator test)
  (symbol "LM393" (in_bom yes) (on_board yes)
    (property "Reference" "U" (at 0 0 0))
    (property "Value" "LM393" (at 0 0 0))
    (property "Datasheet" "https://example.com/lm393.pdf" (at 0 0 0))
    (symbol "LM393_1_1"
      (pin output line (at 7.62 0 180) (length 2.54) (name "OUT" (effects)) (number "1" (effects)))
      (pin input line (at -7.62 2.54 0) (length 2.54) (name "IN-" (effects)) (number "2" (effects)))
      (pin input line (at -7.62 -2.54 0) (length 2.54) (name "IN+" (effects)) (number "3" (effects)))
      (pin power_in line (at 0 7.62 270) (length 2.54) (name "V+" (effects)) (number "4" (effects)))
      (pin power_in line (at 0 -7.62 90) (length 2.54) (name "GND" (effects)) (number "5" (effects)))
    )
  )
)"""

    @Test fun kicadFootprint() {
        val fp = KiCadImport.footprint(kicadMod)
        assertEquals("R_0603_1608Metric", fp.name)
        assertEquals(2, fp.pads.size)
        assertEquals(Point(-0.825, 0.0), fp.pads[0].offset)
        assertEquals(3.0, fp.bodyWidth, 1e-9)
        assertEquals(1.6, fp.bodyDepth, 1e-9)
    }

    @Test fun kicadSymbolAndComponent() {
        val defs = KiCadImport.symbols(kicadSym)
        assertEquals(1, defs.size)
        val d = defs[0]
        assertEquals(5, d.pins.size)
        assertEquals("right", d.pins.first { it.number == "1" }.side)
        assertEquals("left", d.pins.first { it.number == "2" }.side)
        assertEquals("top", d.pins.first { it.number == "4" }.side)
        assertEquals("bottom", d.pins.first { it.number == "5" }.side)
        assertEquals("https://example.com/lm393.pdf", d.datasheet)
        val c = KiCadImport.component(d, null)
        assertEquals(5, c.symbol.pins.size)
        assertFalse(c.isPhysical)
    }

    @Test fun kicadMismatchAndGarbageAreRejected() {
        val d = KiCadImport.symbols(kicadSym)[0]
        assertThrows(IllegalArgumentException::class.java) { KiCadImport.component(d, KiCadImport.footprint(kicadMod)) }
        assertThrows(IllegalArgumentException::class.java) { KiCadImport.footprint("hello") }
        assertThrows(IllegalArgumentException::class.java) { KiCadImport.footprint("(footprint \"x\"") }
        assertThrows(IllegalArgumentException::class.java) { KiCadImport.symbols("(footprint \"x\")") }
    }

    @Test fun kicadPartRoundTripsThroughPcbcomp() {
        val def = KiCadImport.symbols(kicadSym)[0]
        val fp = Footprints.inline("hdr5", 5, 2.54, 12.7, 2.5, 8.0)
        val json = PartBuilder.json(def, fp)
        val c = CustomComponents.parse(json).single()
        assertEquals(5, c.symbol.pins.size)
        assertEquals(5, c.footprint.pads.size)
        assertEquals("LM393", c.name)
    }

    // ---- part editor -------------------------------------------------------------------------------------------------

    @Test fun partBuilderMakesDualRowAndGridFootprints() {
        val dual = PartBuilder.pads(PadPattern.Dual(8, 1.27, 5.4, 0.6))
        assertEquals(8, dual.size)
        assertTrue(dual[0].offset.x < 0 && dual[7].offset.x > 0)
        assertEquals(dual[0].offset.y, dual[7].offset.y, 1e-9)
        assertEquals(-dual[0].offset.y, dual[3].offset.y, 1e-9)
        val dip = PartBuilder.pads(PadPattern.Dual(8, 2.54, 7.62, 1.6, 0.9))
        assertEquals(PadShape.RECT, dip[0].shape); assertEquals(PadShape.ROUND, dip[1].shape)
        val grid = PartBuilder.pads(PadPattern.Grid(3, 3, 0.8, 0.4))
        assertEquals(listOf("A1", "A2", "A3", "B1"), grid.take(4).map { it.number })
        assertThrows(IllegalArgumentException::class.java) { PartBuilder.pads(PadPattern.Dual(7, 1.27, 5.4, 0.6)) }
    }

    @Test fun partBuilderBuildsAUsablePart() {
        val pattern = PadPattern.Dual(8, 1.27, 5.4, 0.6)
        val pins = PartBuilder.defaultPins(pattern).mapIndexed { i, p -> p.copy(name = listOf("A", "B", "C", "GND", "D", "E", "F", "VCC")[i]) }
        val c = PartBuilder.build(PartSpec("My Chip \"X\"", "U", "IC", "MC1", pins, pattern, 4.9, 3.9, 1.5, "202020"))
        assertEquals(8, c.symbol.pins.size)
        assertEquals(8, c.footprint.pads.size)
        assertEquals("MC1", c.value)
        assertTrue(c.pinNamesProvided)
        assertThrows(IllegalArgumentException::class.java) { PartBuilder.build(PartSpec("Bad", "U", "IC", "x", pins.drop(1), pattern)) }
    }

    // ---- BOM and fabrication pack ----------------------------------------------------------------------------------------

    private fun parts(): List<Placement> {
        val r = ComponentLibrary.byId("resistor-1k-0805")!!
        return listOf(Placement("R2", r, Point(1.0, 1.0)), Placement("R1", r, Point(5.0, 1.0)), Placement("R10", r, Point(9.0, 1.0)))
    }

    @Test fun bomGroupsSortsAndPrices() {
        val lines = Bom.lines(parts(), mapOf("resistor-1k-0805" to 0.01))
        assertEquals(1, lines.size)
        assertEquals(listOf("R1", "R2", "R10"), lines[0].refs)
        assertEquals(0.03, lines[0].total!!, 1e-9)
        val none = Bom.lines(parts())
        assertNull(none[0].total)
        assertEquals(1, Bom.total(none).second)
        val csv = Bom.csv(parts(), mapOf("resistor-1k-0805" to 0.01))
        assertTrue(csv.contains("R1 R2 R10"))
        assertTrue(csv.contains("0.03"))
        assertTrue(csv.contains("digikey.com"))
        assertTrue(Supplier.LCSC.link("a b").startsWith("https://www.lcsc.com/"))
    }

    @Test fun fabPackHoldsEverything() {
        val board = Board(30.0, 20.0, pads = listOf(Pad("R1.1", Point(5.0, 5.0), 1.2, "N", 0.0)))
        val files = FabPack.files(board, parts(), "demo", "Demo")
        assertTrue(files.keys.any { it.startsWith("gerber/") && it.endsWith(".gtl") })
        assertTrue("assembly/demo-BOM.csv" in files)
        assertTrue("assembly/demo-positions.csv" in files)
        assertTrue(files.getValue("README.txt").contains("30.0 x 20.0"))
        val names = ArrayList<String>()
        ZipInputStream(FabPack.zip(files).inputStream()).use { z -> generateSequence { z.nextEntry }.forEach { names += it.name } }
        assertEquals(files.keys.toList(), names)
    }

    @Test fun pricesSurviveSaveAndLoad() {
        val d = Design(prices = mapOf("resistor-1k-0805" to 0.012))
        assertEquals(d.prices, ProjectCodec.decode(ProjectCodec.encode(d)).prices)
    }

    // ---- STEP --------------------------------------------------------------------------------------------------------

    private val stepBox = """ISO-10303-21;
HEADER;
FILE_SCHEMA(('AUTOMOTIVE_DESIGN'));
ENDSEC;
DATA;
#1=CARTESIAN_POINT('',(0.,0.,0.));
#2=DIRECTION('',(0.,0.,1.));
#3=DIRECTION('',(1.,0.,0.));
#4=AXIS2_PLACEMENT_3D('',#1,#2,#3);
#5=PLANE('',#4);
#10=CARTESIAN_POINT('',(0.,0.,0.));
#11=CARTESIAN_POINT('',(4.,0.,0.));
#12=CARTESIAN_POINT('',(4.,2.,0.));
#13=CARTESIAN_POINT('',(0.,2.,0.));
#20=VERTEX_POINT('',#10);
#21=VERTEX_POINT('',#11);
#22=VERTEX_POINT('',#12);
#23=VERTEX_POINT('',#13);
#30=DIRECTION('',(1.,0.,0.));
#31=VECTOR('',#30,1.);
#32=LINE('',#10,#31);
#40=EDGE_CURVE('',#20,#21,#32,.T.);
#41=EDGE_CURVE('',#21,#22,#32,.T.);
#42=EDGE_CURVE('',#22,#23,#32,.T.);
#43=EDGE_CURVE('',#23,#20,#32,.T.);
#50=ORIENTED_EDGE('',*,*,#40,.T.);
#51=ORIENTED_EDGE('',*,*,#41,.T.);
#52=ORIENTED_EDGE('',*,*,#42,.T.);
#53=ORIENTED_EDGE('',*,*,#43,.T.);
#60=EDGE_LOOP('',(#50,#51,#52,#53));
#61=FACE_OUTER_BOUND('',#60,.T.);
#62=ADVANCED_FACE('',(#61),#5,.T.);
#70=CYLINDRICAL_SURFACE('',#4,1.);
#71=ADVANCED_FACE('',(#61),#70,.T.);
#80=SPHERICAL_SURFACE('',#4,1.);
#81=ADVANCED_FACE('',(#61),#80,.T.);
ENDSEC;
END-ISO-10303-21;
"""

    @Test fun stepReadsPlanarAndCylindricalFacesAndCountsTheRest() {
        val r = StepImport.parse(stepBox, 0x333333)
        assertEquals(2, r.faces)
        assertEquals(1, r.skipped)
        assertTrue(r.meshes[0].vertexCount >= 6)
    }

    @Test fun stepRejectsNonStepAndEmptyFiles() {
        assertThrows(IllegalArgumentException::class.java) { StepImport.parse("hello", 0) }
        assertThrows(IllegalArgumentException::class.java) { StepImport.parse("ISO-10303-21;\nDATA;\n#1=CARTESIAN_POINT('',(0.,0.,0.));\nENDSEC;", 0) }
    }

    @Test fun stepModelCanBeUsedInAComponentFile() {
        val json = "{\"name\":\"Box\",\"symbol\":{\"pins\":[{\"number\":\"1\"}]},\"model3d\":{\"step\":" + "\"" + stepBox.replace("\n", "\\n").replace("'", "'") + "\"}}"
        val c = CustomComponents.parse(json).single()
        assertNotNull(c.model3d.meshes)
    }
}
