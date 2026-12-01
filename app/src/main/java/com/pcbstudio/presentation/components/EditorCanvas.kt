package com.pcbstudio.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import com.pcbstudio.domain.model.Point

/**
 * Zoomable canvas drawing in millimetre world coordinates. Two fingers pan and zoom; one finger
 * reports taps, long presses and drags in world coordinates. Never mirrored in RTL locales.
 */
@Composable
fun EditorCanvas(
    modifier: Modifier = Modifier,
    onTap: (Point) -> Unit = {},
    onLongPress: (Point) -> Unit = {},
    onDragEnd: (from: Point, to: Point) -> Unit = { _, _ -> },
    draw: DrawScope.(pixelsPerMm: Float) -> Unit,
) {
    var scale by remember { mutableFloatStateOf(8f) }
    var origin by remember { mutableStateOf(Offset(80f, 80f)) }
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val dragEnd by rememberUpdatedState(onDragEnd)

    fun world(p: Offset) = Point(((p.x - origin.x) / scale).toDouble(), ((p.y - origin.y) / scale).toDouble())

    Canvas(
        modifier.clipToBounds().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var last = down.position
                var dragged = false
                var multiTouch = false
                var endTime = down.uptimeMillis
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.changes.count { it.pressed } > 1) {
                        multiTouch = true
                        val zoom = event.calculateZoom()
                        val centroid = event.calculateCentroid()
                        if (centroid != Offset.Unspecified) {
                            val next = (scale * zoom).coerceIn(1f, 120f)
                            origin = centroid - (centroid - origin) * (next / scale) + event.calculatePan()
                            scale = next
                        }
                    }
                    event.changes.firstOrNull { it.id == down.id }?.let {
                        last = it.position
                        endTime = it.uptimeMillis
                        if ((it.position - down.position).getDistance() > viewConfiguration.touchSlop) dragged = true
                    }
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                    if (event.changes.none { it.pressed }) break
                }
                if (!multiTouch) {
                    when {
                        dragged -> dragEnd(world(down.position), world(last))
                        // Long press fires on release.
                        endTime - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis -> longPress(world(last))
                        else -> tap(world(last))
                    }
                }
            }
        },
    ) {
        withTransform({
            translate(origin.x, origin.y)
            scale(scale, scale, Offset.Zero)
        }) { draw(scale) }
    }
}

/** Converts a world point (mm) to a canvas offset. */
fun Point.toOffset() = Offset(x.toFloat(), y.toFloat())
