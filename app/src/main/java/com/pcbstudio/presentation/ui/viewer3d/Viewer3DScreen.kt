package com.pcbstudio.presentation.ui.viewer3d

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.presentation.icons.AppIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pcbstudio.domain.model.Board
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.render3d.Mesh
import com.pcbstudio.engine.render3d.MeshFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Interactive OpenGL ES 3.0 preview: one finger orbits, pinch zooms. */
@Composable
fun Viewer3DScreen(board: Board, design: Design, maskRgb: Int = 0x0B6B3A, traceRgb: Int = 0xC9A227, padRgb: Int = 0xD4AF37) {
    var meshes by remember { mutableStateOf<List<Mesh>>(emptyList()) }
    var view by remember { mutableStateOf<BoardGlView?>(null) }
    LaunchedEffect(board, design, maskRgb, traceRgb, padRgb) {
        meshes = withContext(Dispatchers.Default) {
            MeshFactory.board(board, maskRgb = maskRgb, traceRgb = traceRgb, padRgb = padRgb) + DesignUseCases.placements(design).flatMap { p ->
                MeshFactory.component(p.component).map { placeMesh(it, p.at.x, p.at.y, p.rotation) }
            }
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, view) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) view?.onPause()
            if (event == Lifecycle.Event.ON_RESUME) view?.onResume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { context -> BoardGlView(context).also { view = it } },
            update = { it.show(meshes, board.width.toFloat(), board.height.toFloat()) },
            modifier = Modifier.fillMaxSize(),
        )
        Column(Modifier.align(Alignment.TopEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton({ view?.zoomBy(1.4f) }) { Icon(AppIcons.Add, stringResource(R.string.zoom_in)) }
            FilledTonalIconButton({ view?.zoomBy(1f / 1.4f) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
            FilledTonalIconButton({ view?.resetView() }) { Icon(AppIcons.Fit, stringResource(R.string.reset_view)) }
        }
    }
}

/** Rotates a component mesh about the vertical axis (same sense as footprint pads) and moves it. */
private fun placeMesh(mesh: Mesh, x: Double, z: Double, quarterTurns: Int): Mesh {
    val out = mesh.data.copyOf()
    for (i in out.indices step 3) {
        repeat(Math.floorMod(quarterTurns, 4)) {
            val px = out[i]
            out[i] = -out[i + 2]
            out[i + 2] = px
        }
        // Triples alternate position, normal; only positions are translated.
        if (i % 6 == 0) { out[i] += x.toFloat(); out[i + 2] += z.toFloat() }
    }
    return Mesh(out, mesh.rgb)
}
