package com.pcbstudio.presentation.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.pcbstudio.domain.graphics.CircleShape
import com.pcbstudio.domain.graphics.LineShape
import com.pcbstudio.domain.graphics.Palette
import com.pcbstudio.domain.graphics.PolyShape
import com.pcbstudio.domain.graphics.Shape
import com.pcbstudio.domain.graphics.TextAnchor
import com.pcbstudio.domain.graphics.TextShape
import com.pcbstudio.domain.model.Point

/** Converts a packed ARGB int (as used by the core drawing model) to a Compose colour. */
fun argbColor(argb: Int): Color = Color(argb)

fun Point.toOffset() = Offset(x.toFloat(), y.toFloat())

private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

/**
 * Draws backend-neutral [shapes] (millimetres) with [palette]. Call inside the world transform of
 * [EditorCanvas]; [pixelsPerMm] keeps text crisp at every zoom level.
 */
fun DrawScope.drawShapes(shapes: List<Shape>, palette: Palette, pixelsPerMm: Float) {
    fun col(c: Int) = argbColor(palette.resolve(c))
    for (s in shapes) when (s) {
        is LineShape -> drawLine(col(s.color), s.a.toOffset(), s.b.toOffset(), s.width.toFloat(), StrokeCap.Round)
        is PolyShape -> {
            if (s.points.size < 2) continue
            val path = Path().apply {
                moveTo(s.points[0].x.toFloat(), s.points[0].y.toFloat())
                for (i in 1 until s.points.size) lineTo(s.points[i].x.toFloat(), s.points[i].y.toFloat())
                if (s.closed) close()
            }
            val fill = s.fill; val stroke = s.stroke
            if (s.closed && fill != null) drawPath(path, col(fill))
            if (stroke != null) drawPath(path, col(stroke),
                style = Stroke(s.width.toFloat(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        is CircleShape -> {
            val fill = s.fill; val stroke = s.stroke
            if (fill != null) drawCircle(col(fill), s.radius.toFloat(), s.center.toOffset())
            if (stroke != null) drawCircle(col(stroke), s.radius.toFloat(), s.center.toOffset(), style = Stroke(s.width.toFloat()))
        }
        is TextShape -> drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            textPaint.color = palette.resolve(s.color)
            textPaint.textSize = (s.size * pixelsPerMm).toFloat()
            textPaint.typeface = if (s.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            textPaint.textAlign = when (s.anchor) {
                TextAnchor.START -> Paint.Align.LEFT; TextAnchor.CENTER -> Paint.Align.CENTER; TextAnchor.END -> Paint.Align.RIGHT
            }
            // Vertically centre on the anchor, like the SVG export does.
            val metrics = textPaint.fontMetrics
            val baseline = -(metrics.ascent + metrics.descent) / 2f
            native.save()
            native.translate(s.at.x.toFloat(), s.at.y.toFloat())
            native.scale(1f / pixelsPerMm, 1f / pixelsPerMm)
            if (s.rotation != 0) native.rotate(s.rotation.toFloat())
            native.drawText(s.text, 0f, baseline, textPaint)
            native.restore()
        }
    }
}
