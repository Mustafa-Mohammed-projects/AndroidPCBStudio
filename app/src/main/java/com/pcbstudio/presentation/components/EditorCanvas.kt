package com.pcbstudio.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import com.pcbstudio.domain.graphics.Bounds
import com.pcbstudio.domain.model.Point

/** Pan/zoom state of a canvas, hoisted so screens can fit the view or zoom with buttons. */
@Stable
class CanvasState(initialScale: Float = 8f, initialOrigin: Offset = Offset(40f, 40f)) {
    var scale by mutableFloatStateOf(initialScale)
    var origin by mutableStateOf(initialOrigin)
    var size by mutableStateOf(Size.Zero)

    fun world(p: Offset) = Point(((p.x - origin.x) / scale).toDouble(), ((p.y - origin.y) / scale).toDouble())

    /** Centres [area] (mm) in the viewport. No-op until the canvas has been measured. */
    fun fit(area: Bounds, margin: Float = 24f) {
        if (size.width <= 0f || size.height <= 0f || area.width <= 0.0 || area.height <= 0.0) return
        val s = minOf((size.width - 2 * margin) / area.width.toFloat(), (size.height - 2 * margin) / area.height.toFloat())
            .coerceIn(1f, 120f)
        scale = s
        origin = Offset(
            size.width / 2f - (area.center.x.toFloat()) * s,
            size.height / 2f - (area.center.y.toFloat()) * s,
        )
    }

    fun zoomBy(factor: Float) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val next = (scale * factor).coerceIn(1f, 120f)
        origin = c - (c - origin) * (next / scale)
        scale = next
    }
}

/**
 * Zoomable canvas drawing in millimetre world coordinates (never mirrored in RTL).
 * Two fingers pan and zoom. One finger: tap, long press (fires on release), or drag. A drag first
 * asks [onDragStart]; when it returns false the one-finger drag pans the view instead.
 */
@Composable
fun EditorCanvas(
    state: CanvasState,
    modifier: Modifier = Modifier,
    onTap: (Point) -> Unit = {},
    onLongPress: (Point) -> Unit = {},
    onDragStart: (Point) -> Boolean = { false },
    onDrag: (Point) -> Unit = {},
    onDragEnd: (Point) -> Unit = {},
    draw: DrawScope.(pixelsPerMm: Float) -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val dragStart by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)

    Canvas(
        modifier.clipToBounds().pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var dragging = false
                var panning = false
                var multiTouch = false
                var moved = false
                var last = down.position
                var endTime = down.uptimeMillis
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed > 1) {
                        if (dragging) { dragEnd(state.world(last)); dragging = false }
                        multiTouch = true
                        val zoom = event.calculateZoom()
                        val centroid = event.calculateCentroid()
                        if (centroid != Offset.Unspecified) {
                            val next = (state.scale * zoom).coerceIn(1f, 120f)
                            state.origin = centroid - (centroid - state.origin) * (next / state.scale) + event.calculatePan()
                            state.scale = next
                        }
                    } else if (!multiTouch) {
                        event.changes.firstOrNull { it.id == down.id }?.let { change ->
                            val delta = change.position - last
                            last = change.position
                            endTime = change.uptimeMillis
                            if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                if (dragStart(state.world(down.position))) dragging = true else panning = true
                            }
                            if (moved) {
                                if (dragging) drag(state.world(change.position))
                                else if (panning) state.origin += delta
                            }
                        }
                    }
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                    if (event.changes.none { it.pressed }) break
                }
                when {
                    multiTouch -> Unit
                    dragging -> dragEnd(state.world(last))
                    moved -> Unit
                    endTime - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis -> longPress(state.world(last))
                    else -> tap(state.world(last))
                }
            }
        },
    ) {
        if (state.size != size) state.size = size
        withTransform({
            translate(state.origin.x, state.origin.y)
            scale(state.scale, state.scale, Offset.Zero)
        }) { draw(state.scale) }
    }
}
