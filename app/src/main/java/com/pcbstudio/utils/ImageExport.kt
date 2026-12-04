package com.pcbstudio.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.pcbstudio.domain.graphics.Bounds
import com.pcbstudio.domain.graphics.CircleShape
import com.pcbstudio.domain.graphics.LineShape
import com.pcbstudio.domain.graphics.Palette
import com.pcbstudio.domain.graphics.PolyShape
import com.pcbstudio.domain.graphics.Shape
import com.pcbstudio.domain.graphics.TextAnchor
import com.pcbstudio.domain.graphics.TextShape
import java.io.ByteArrayOutputStream

/** Renders backend-neutral shapes to PNG or PDF with the Android graphics API (no Compose involved). */
object ImageExport {
    private const val MAX_SIDE = 8000

    /** Draws [shapes] so that [view] (mm) fills a canvas that is [pxPerMm] pixels per mm. */
    private fun draw(canvas: Canvas, shapes: List<Shape>, view: Bounds, palette: Palette, background: Int?, pxPerMm: Float) {
        if (background != null) canvas.drawColor(palette.resolve(background))
        canvas.save()
        canvas.scale(pxPerMm, pxPerMm)
        canvas.translate(-view.minX.toFloat(), -view.minY.toFloat())
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        for (s in shapes) when (s) {
            is LineShape -> {
                strokePaint.color = palette.resolve(s.color); strokePaint.strokeWidth = s.width.toFloat()
                canvas.drawLine(s.a.x.toFloat(), s.a.y.toFloat(), s.b.x.toFloat(), s.b.y.toFloat(), strokePaint)
            }
            is PolyShape -> if (s.points.size >= 2) {
                val path = Path()
                path.moveTo(s.points[0].x.toFloat(), s.points[0].y.toFloat())
                for (i in 1 until s.points.size) path.lineTo(s.points[i].x.toFloat(), s.points[i].y.toFloat())
                if (s.closed) path.close()
                val fill = s.fill; val stroke = s.stroke
                if (s.closed && fill != null) { fillPaint.color = palette.resolve(fill); canvas.drawPath(path, fillPaint) }
                if (stroke != null) { strokePaint.color = palette.resolve(stroke); strokePaint.strokeWidth = s.width.toFloat(); canvas.drawPath(path, strokePaint) }
            }
            is CircleShape -> {
                val fill = s.fill; val stroke = s.stroke
                if (fill != null) { fillPaint.color = palette.resolve(fill); canvas.drawCircle(s.center.x.toFloat(), s.center.y.toFloat(), s.radius.toFloat(), fillPaint) }
                if (stroke != null) { strokePaint.color = palette.resolve(stroke); strokePaint.strokeWidth = s.width.toFloat(); canvas.drawCircle(s.center.x.toFloat(), s.center.y.toFloat(), s.radius.toFloat(), strokePaint) }
            }
            is TextShape -> {
                text.color = palette.resolve(s.color)
                text.textSize = (s.size * pxPerMm).toFloat()
                text.typeface = if (s.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                text.textAlign = when (s.anchor) {
                    TextAnchor.START -> Paint.Align.LEFT; TextAnchor.CENTER -> Paint.Align.CENTER; TextAnchor.END -> Paint.Align.RIGHT
                }
                val m = text.fontMetrics
                canvas.save()
                canvas.translate(s.at.x.toFloat(), s.at.y.toFloat())
                canvas.scale(1f / pxPerMm, 1f / pxPerMm)
                if (s.rotation != 0) canvas.rotate(s.rotation.toFloat())
                canvas.drawText(s.text, 0f, -(m.ascent + m.descent) / 2f, text)
                canvas.restore()
            }
        }
        canvas.restore()
    }

    /** PNG at [pxPerMm] pixels per millimetre, reduced if the picture would exceed [MAX_SIDE] pixels. */
    fun png(shapes: List<Shape>, view: Bounds, palette: Palette, background: Int?, pxPerMm: Float = 14f): ByteArray {
        val k = minOf(pxPerMm, MAX_SIDE / view.width.toFloat(), MAX_SIDE / view.height.toFloat())
        val bitmap = Bitmap.createBitmap((view.width * k).toInt().coerceAtLeast(1), (view.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap), shapes, view, palette, background, k)
            val out = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encoding failed" }
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    /** One-page vector PDF; the page is [view] at true size (1 mm = 72/25.4 points). */
    fun pdf(shapes: List<Shape>, view: Bounds, palette: Palette, background: Int?): ByteArray {
        val pt = 72f / 25.4f
        val doc = PdfDocument()
        try {
            val info = PdfDocument.PageInfo.Builder((view.width * pt).toInt().coerceAtLeast(1), (view.height * pt).toInt().coerceAtLeast(1), 1).create()
            val page = doc.startPage(info)
            draw(page.canvas, shapes, view, palette, background, pt)
            doc.finishPage(page)
            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            return out.toByteArray()
        } finally {
            doc.close()
        }
    }
}
