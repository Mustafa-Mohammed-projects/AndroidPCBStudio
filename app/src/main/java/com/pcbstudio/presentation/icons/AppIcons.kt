package com.pcbstudio.presentation.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Outline icon set (24 dp grid, 1.8 stroke, round caps), defined from SVG path data. */
object AppIcons {
    private fun icon(name: String, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (d in paths) b.addPath(
            pathData = addPathNodes(d), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
        return b.build()
    }

    val Back = icon("back", "M15 5l-7 7 7 7")
    val Undo = icon("undo", "M9 14L4 9l5-5", "M4 9h10a6 6 0 010 12h-3")
    val Redo = icon("redo", "M15 14l5-5-5-5", "M20 9H10a6 6 0 000 12h3")
    val Export = icon("export", "M12 15V4", "M8 8l4-4 4 4", "M5 13v6a1 1 0 001 1h12a1 1 0 001-1v-6")
    val Add = icon("add", "M12 5v14", "M5 12h14")
    val Select = icon("select", "M5 3l13 7-6 2-2 6z")
    val Wire = icon("wire", "M4 18h6V6h10", "M2.5 18a1.5 1.5 0 103 0 1.5 1.5 0 10-3 0", "M18.5 6a1.5 1.5 0 103 0 1.5 1.5 0 10-3 0")
    val Chip = icon("chip", "M7 7h10v10H7z", "M10 3v4M14 3v4M10 17v4M14 17v4M3 10h4M3 14h4M17 10h4M17 14h4")
    val Text = icon("text", "M5 6V4h14v2", "M12 4v16", "M9 20h6")
    val Ruler = icon("ruler", "M3 15L15 3l6 6L9 21z", "M7 11l2 2M10 8l2 2M13 5l2 2")
    val Rotate = icon("rotate", "M20 12a8 8 0 11-2.5-5.8", "M20 4v5h-5")
    val Fit = icon("fit", "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val Delete = icon("delete", "M4 7h16", "M9 7V4h6v3", "M6 7l1 13h10l1-13", "M10 11v5M14 11v5")
    val Copy = icon("copy", "M9 9h11v11H9z", "M5 15V4h11")
    val Edit = icon("edit", "M4 20h4L19 9l-4-4L4 16z", "M13 7l4 4")
    val Settings = icon("settings", "M12 15a3 3 0 100-6 3 3 0 000 6z",
        "M19 12l2-1-1-3-2 .5-1.5-1.5L17 5l-3-1-1 2h-2L10 4 7 5l.5 2L6 8.5 4 8l-1 3 2 1v1l-2 1 1 3 2-.5 1.5 1.5L7 19l3 1 1-2h2l1 2 3-1-.5-2 1.5-1.5 2 .5 1-3-2-1z")
    val More = icon("more", "M12 6h.01M12 12h.01M12 18h.01")
    val Route = icon("route", "M5 19V9a4 4 0 014-4h6", "M12 2l3 3-3 3", "M5 19h.01", "M19 19a2 2 0 100-4 2 2 0 000 4z", "M7 17h10")
    val Layers = icon("layers", "M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5")
    val Search = icon("search", "M11 18a7 7 0 100-14 7 7 0 000 14z", "M20 20l-4-4")
    val Folder = icon("folder", "M3 7a2 2 0 012-2h4l2 2h8a2 2 0 012 2v8a2 2 0 01-2 2H5a2 2 0 01-2-2z")
    val Import = icon("import", "M12 4v11", "M8 11l4 4 4-4", "M5 19h14")
    val Schematic = icon("schematic", "M3 12h5", "M8 8l2 8 2-8 2 8 2-8", "M18 12h3")
    val Board = icon("board", "M4 6h16v12H4z", "M8 10h4v4", "M16 9v6", "M8 14h.01")
    val Cube = icon("cube", "M12 3l8 4.5v9L12 21l-8-4.5v-9z", "M12 12l8-4.5M12 12v9M12 12L4 7.5")
    val Wave = icon("wave", "M3 12c3-8 6-8 9 0s6 8 9 0")
    val Eye = icon("eye", "M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z", "M12 15a3 3 0 100-6 3 3 0 000 6z")
    val Check = icon("check", "M5 12l5 5 9-10")
    val Warning = icon("warning", "M12 4l9 16H3z", "M12 10v4M12 17h.01")
    val Chevron = icon("chevron", "M9 5l7 7-7 7")
}
