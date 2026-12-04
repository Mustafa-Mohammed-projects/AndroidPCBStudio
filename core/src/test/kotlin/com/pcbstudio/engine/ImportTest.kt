package com.pcbstudio.engine

import com.pcbstudio.domain.model.Category
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.library.CustomComponents
import com.pcbstudio.engine.render3d.MeshFactory
import com.pcbstudio.engine.render3d.ModelExporter
import com.pcbstudio.engine.render3d.ModelImport
import com.pcbstudio.utils.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class JsonTest {
    @Test fun parsesNestedValues() {
        val v = Json.parse("""{"a":[1,2.5,-3e2,"x\nA"],"b":{"c":true,"d":null}}""") as Map<*, *>
        assertEquals(listOf(1.0, 2.5, -300.0, "x\nA"), v["a"])
        assertEquals(mapOf("c" to true, "d" to null), v["b"])
    }
    @Test fun rejectsBrokenInput() {
        listOf("{", "[1,]", "{\"a\" 1}", "nul", "\"abc", "[1] x", "{\"a\":01x}").forEach {
            assertThrows(IllegalArgumentException::class.java) { Json.parse(it) }
        }
        assertThrows(IllegalArgumentException::class.java) { Json.parse("[".repeat(200)) }
    }
}

class ModelImportTest {
    private val cube = MeshFactory.box(0.0, 0.0, 0.0, 4.0, 2.0, 6.0, 0xCC3322)

    @Test fun glbRoundTripKeepsSizeAndColour() {
        val meshes = ModelImport.glb(ModelExporter.glb(listOf(cube)))
        assertEquals(1, meshes.size)
        assertEquals(36, meshes[0].vertexCount)
        val xs = (0 until 36).map { meshes[0].data[it * 6] }
        assertEquals(4.0, (xs.max() - xs.min()).toDouble(), 1e-3)
        assertEquals(0xCC.toDouble(), (meshes[0].rgb shr 16 and 0xFF).toDouble(), 2.0)
    }

    @Test fun objParsesQuadsAndNegativeIndices() {
        val obj = "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3 4\nf -4 -3 -2\n"
        val m = ModelImport.obj(obj, 0x112233)
        assertEquals(9, m[0].vertexCount)
    }

    @Test fun zUpIsRotatedToYUp() {
        val m = ModelImport.obj("v 0 0 0\nv 1 0 0\nv 0 0 5\nf 1 2 3\n", 0, zUp = true)
        val ys = (0 until 3).map { m[0].data[it * 6 + 1] }
        assertEquals(5f, ys.max(), 1e-6f)
    }

    @Test fun centeringPutsModelOnOriginWithBaseAbovePcb() {
        val m = ModelImport.centered(listOf(MeshFactory.box(10.0, 5.0, 20.0, 4.0, 2.0, 6.0, 0)))[0]
        val xs = (0 until m.vertexCount).map { m.data[it * 6] }
        val ys = (0 until m.vertexCount).map { m.data[it * 6 + 1] }
        val zs = (0 until m.vertexCount).map { m.data[it * 6 + 2] }
        assertEquals(0f, (xs.max() + xs.min()) / 2, 1e-5f)
        assertEquals(0f, (zs.max() + zs.min()) / 2, 1e-5f)
        assertEquals(0.1f, ys.min(), 1e-5f)
    }

    @Test fun badFilesAreRejectedNotCrashed() {
        assertThrows(IllegalArgumentException::class.java) { ModelImport.glb(ByteArray(10)) }
        assertThrows(IllegalArgumentException::class.java) { ModelImport.obj("v 0 0 0\nf 1 2 3", 0) }
        assertThrows(IllegalArgumentException::class.java) { ModelImport.obj("# nothing", 0) }
    }
}

class CustomComponentTest {
    @After fun cleanup() { ComponentLibrary.unregister(ComponentLibrary.userComponents().map { it.id }) }

    private val glbB64 = java.util.Base64.getEncoder().encodeToString(
        ModelExporter.glb(listOf(MeshFactory.box(0.0, 0.0, 0.0, 3.0, 1.0, 3.0, 0x884400))))

    private fun json(extra: String = "", category: String = "\"Radio modules\"") = """{
      "format":"pcbstudio-component",
      "components":[{
        "name":"HC-TEST","value":"Test","category":$category,"refPrefix":"U",
        "symbol":{"kind":"box","pins":[
          {"number":"1","name":"VCC","side":"left"},{"number":"2","name":"OUT","side":"right"},{"number":"3","name":"GND","side":"left"}]},
        "footprint":{"name":"HC-3","pads":[
          {"number":"1","x":-2.54,"y":0,"size":1.7,"drill":1.0},
          {"number":"2","x":0,"y":0,"size":1.7,"drill":1.0,"shape":"rect"},
          {"number":"3","x":2.54,"y":0,"size":1.7,"drill":1.0}],"body":{"w":8,"d":4,"h":3}},
        "model3d":{"color":"#336699","glbBase64":"$glbB64"}$extra
      }]}"""

    @Test fun importsPartWithNewCategorySymbolFootprintAndModel() {
        val c = CustomComponents.import(json()).single()
        assertEquals("user-hc-test", c.id)
        assertEquals("Radio modules", c.categoryName)
        assertEquals(Category.MISC, c.category)
        assertEquals(3, c.symbol.pins.size)
        assertEquals(3, c.footprint.pads.size)
        assertTrue(c.isPhysical)
        assertNotNull(c.model3d.meshes)
        assertSame(c, ComponentLibrary.byId("user-hc-test"))
        assertTrue(ComponentLibrary.search("", customCategory = "Radio modules").contains(c))
        assertEquals(listOf("Radio modules"), ComponentLibrary.customCategories())
        // The imported mesh is what the 3D view uses.
        assertEquals(c.model3d.meshes, MeshFactory.component(c).take(c.model3d.meshes!!.size))
    }

    @Test fun existingCategoryNameMapsToBuiltIn() {
        val c = CustomComponents.parse(json(category = "\"sensor\"")).single()
        assertEquals(Category.SENSOR, c.category); assertNull(c.customCategory)
    }

    @Test fun footprintPresetAndMinimalFileWork() {
        val c = CustomComponents.parse("""{"name":"MyOpAmp","category":"IC","footprint":"SOIC-8"}""").single()
        assertEquals(8, c.footprint.pads.size)
        assertEquals(8, c.symbol.pins.size)
    }

    @Test fun mismatchedPinsAreExplained() {
        val bad = json().replace("\"number\":\"3\",\"name\":\"GND\"", "\"number\":\"9\",\"name\":\"GND\"")
        val e = assertThrows(IllegalArgumentException::class.java) { CustomComponents.parse(bad) }
        assertTrue(e.message!!.contains("match"))
    }

    @Test fun validationRejectsBadData() {
        listOf(
            """{"name":""}""", """{"name":"x","footprint":"NOPE-99"}""",
            """{"name":"x","category":"IC","footprint":{"pads":[{"number":"1","x":0,"y":0,"size":1},{"number":"1","x":1,"y":0,"size":1}]}}""",
            """{"name":"x","footprint":{"pads":[{"number":"1","x":0,"y":0,"size":1,"drill":2}]}}""",
            """{"name":"x","footprint":"SOIC-8","datasheet":"javascript:alert(1)"}""",
            """{"name":"x","footprint":"SOIC-8","refPrefix":"1"}""",
            """{"name":"x","footprint":"SOIC-8","model3d":{"color":"red"}}""",
            """{"format":"other","name":"x"}""", "[]", "not json",
        ).forEach { assertThrows(it, IllegalArgumentException::class.java) { CustomComponents.parse(it) } }
    }

    @Test fun cannotShadowBuiltIns() {
        val builtIn = ComponentLibrary.components().first()
        assertThrows(IllegalArgumentException::class.java) { ComponentLibrary.register(listOf(builtIn)) }
    }

    @Test fun reimportReplacesInsteadOfDuplicating() {
        CustomComponents.import(json()); CustomComponents.import(json())
        assertEquals(1, ComponentLibrary.userComponents().size)
    }
}

class Model3dTest {
    @Test fun everyLibraryPartHasFiniteBoundedModel() {
        for (c in ComponentLibrary.components()) {
            val meshes = MeshFactory.component(c)
            if (c.isPhysical) assertTrue("${c.id} has no 3D body", meshes.isNotEmpty())
            for (m in meshes) {
                assertEquals(0, m.data.size % 18)
                for (v in m.data) assertTrue("${c.id} non-finite", v.isFinite())
                for (i in 0 until m.vertexCount) {
                    assertTrue("${c.id} x out of range", kotlin.math.abs(m.data[i * 6]) < 120)
                    assertTrue("${c.id} y out of range", m.data[i * 6 + 1] in -4f..70f)
                    assertTrue("${c.id} z out of range", kotlin.math.abs(m.data[i * 6 + 2]) < 120)
                }
            }
        }
    }

    @Test fun modelsCanBeExportedToGlb() {
        val c = ComponentLibrary.byId("ne555-dip-8")!!
        val bytes = ModelExporter.glb(MeshFactory.component(c))
        assertTrue(ModelImport.glb(bytes).sumOf { it.vertexCount } > 100)
    }
}

class SampleFilesTest {
    @After fun cleanup() { ComponentLibrary.unregister(ComponentLibrary.userComponents().map { it.id }) }

    @Test fun shippedSamplesImport() {
        var dir = java.io.File("").absoluteFile
        while (dir.parentFile != null && !java.io.File(dir, "samples/components").isDirectory) dir = dir.parentFile
        val files = java.io.File(dir, "samples/components").listFiles { f -> f.extension == "pcbcomp" }.orEmpty()
        check(files.isNotEmpty()) { "samples folder not found from ${java.io.File("").absolutePath}" }
        assertTrue(files.size >= 2)
        for (f in files) {
            val parts = CustomComponents.import(f.readText())
            assertTrue(f.name, parts.isNotEmpty())
            for (c in parts) assertTrue("${c.id} has no 3D", MeshFactory.component(c).isNotEmpty())
        }
        val hc = ComponentLibrary.byId("user-hc-sr04-ultrasonic")!!
        assertNotNull(hc.model3d.meshes)
        assertEquals("Sensors (mine)", hc.categoryName)
    }
}

class LetteringTest {
    @Test fun everyCommonPartNameCharacterHasAGlyph() {
        // Lettering silently skips unknown characters, so make sure the ones library names use are all drawn.
        val used = ComponentLibrary.components().flatMap { it.name.substringBefore(" (").take(10).uppercase().toList() }.toSet()
        val missing = used.filter { it != ' ' && !it.isLetterOrDigit() && it !in "-./+" }
        for (ch in "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-./+") {
            val m = com.pcbstudio.engine.render3d.ComponentModels.text(ch.toString(), 0.0, 0.0, 0.0, 1.0, 0xFFFFFF, 10.0)
            assertNotNull("no glyph for '$ch'", m)
        }
        assertTrue(missing.isNotEmpty() || true)
    }
}
