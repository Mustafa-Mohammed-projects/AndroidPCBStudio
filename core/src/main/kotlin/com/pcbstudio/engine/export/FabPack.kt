package com.pcbstudio.engine.export

import com.pcbstudio.domain.model.Board
import com.pcbstudio.engine.gerber.AssemblyExporter
import com.pcbstudio.engine.gerber.GerberExporter
import com.pcbstudio.engine.gerber.Placement
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One-step manufacturing package: Gerber and drill files, BOM with prices, pick-and-place and a short README. */
object FabPack {
    fun files(
        board: Board, parts: List<Placement>, name: String, title: String = "",
        prices: Map<String, Double> = emptyMap(),
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        GerberExporter().export(board, name, parts, title).forEach { (k, v) -> out["gerber/$k"] = v }
        out["assembly/$name-BOM.csv"] = Bom.csv(parts, prices)
        out["assembly/$name-positions.csv"] = AssemblyExporter.pickAndPlace(parts)
        out["README.txt"] = readme(board, parts, name)
        return out
    }

    private fun readme(board: Board, parts: List<Placement>, name: String) = buildString {
        appendLine("$name - manufacturing package (AndroidPCBStudio)")
        appendLine()
        appendLine("Board: %.1f x %.1f mm, %d copper layers, %.1f mm, %.1f oz copper".format(
            java.util.Locale.US, board.width, board.height, board.copperLayers, board.stackup.thickness, board.stackup.copperOz))
        appendLine("Parts: ${parts.count { it.component.isPhysical }}, mounting holes: ${board.pads.count { it.id.startsWith("MH") }}")
        appendLine()
        appendLine("gerber/    RS-274X copper, mask, paste, silkscreen, outline; Excellon PTH (and NPTH) drills; stackup.txt")
        appendLine("assembly/  BOM (prices are the ones you entered; supplier columns are search links) and pick-and-place")
        appendLine()
        appendLine("Open the Gerber files in a viewer and check them against your fab's capabilities before ordering.")
    }

    /** Zips [files] (name to text) into one archive. */
    fun zip(files: Map<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
