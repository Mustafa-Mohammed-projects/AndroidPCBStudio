package com.pcbstudio.engine.render2d

import com.pcbstudio.domain.graphics.*
import java.util.Locale

/** Serialises [Shape]s to a standalone SVG document. */
object SvgExporter {
    private fun n(v: Double) = String.format(Locale.US, "%.3f", v)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun paint(attr: String, color: Int?, p: Palette): String {
        if (color == null) return "$attr=\"none\""
        val c = p.resolve(color)
        val rgb = String.format("#%06X", c and 0xFFFFFF)
        val a = (c ushr 24) / 255.0
        val opacity = if (a < 0.999) " $attr-opacity=\"${n(a)}\"" else ""
        return "$attr=\"$rgb\"$opacity"
    }

    /**
     * @param view region to show in millimetres.
     * @param scale pixels per millimetre for the width and height attributes.
     */
    fun export(shapes: List<Shape>, view: Bounds, palette: Palette, background: Int? = palette.background, scale: Double = 10.0): String =
        buildString {
            appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="${n(view.width * scale)}" height="${n(view.height * scale)}" viewBox="${n(view.minX)} ${n(view.minY)} ${n(view.width)} ${n(view.height)}">""")
            if (background != null) {
                appendLine("""<rect x="${n(view.minX)}" y="${n(view.minY)}" width="${n(view.width)}" height="${n(view.height)}" ${paint("fill", background, palette)}/>""")
            }
            for (s in shapes) when (s) {
                is LineShape -> appendLine("""<line x1="${n(s.a.x)}" y1="${n(s.a.y)}" x2="${n(s.b.x)}" y2="${n(s.b.y)}" ${paint("stroke", s.color, palette)} stroke-width="${n(s.width)}" stroke-linecap="round"/>""")
                is PolyShape -> {
                    val pts = s.points.joinToString(" ") { "${n(it.x)},${n(it.y)}" }
                    val tag = if (s.closed) "polygon" else "polyline"
                    val fill = if (s.closed) paint("fill", s.fill, palette) else "fill=\"none\""
                    appendLine("""<$tag points="$pts" $fill ${paint("stroke", s.stroke, palette)} stroke-width="${n(s.width)}" stroke-linejoin="round" stroke-linecap="round"/>""")
                }
                is CircleShape -> appendLine("""<circle cx="${n(s.center.x)}" cy="${n(s.center.y)}" r="${n(s.radius)}" ${paint("fill", s.fill, palette)} ${paint("stroke", s.stroke, palette)} stroke-width="${n(s.width)}"/>""")
                is TextShape -> {
                    val anchor = when (s.anchor) { TextAnchor.START -> "start"; TextAnchor.CENTER -> "middle"; TextAnchor.END -> "end" }
                    val rot = if (s.rotation != 0) """ transform="rotate(${s.rotation} ${n(s.at.x)} ${n(s.at.y)})"""" else ""
                    val weight = if (s.bold) " font-weight=\"700\"" else ""
                    appendLine("""<text x="${n(s.at.x)}" y="${n(s.at.y)}" font-size="${n(s.size)}" font-family="sans-serif" text-anchor="$anchor" dominant-baseline="central"$weight ${paint("fill", s.color, palette)}$rot>${esc(s.text)}</text>""")
                }
            }
            appendLine("</svg>")
        }
}
