package com.pcbstudio.presentation.ui.viewer3d

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.pcbstudio.engine.render3d.Mesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** GL surface with orbit camera controls. */
@SuppressLint("ViewConstructor")
class BoardGlView(context: Context) : GLSurfaceView(context) {
    private val renderer = BoardRenderer()
    private var lastX = 0f
    private var lastY = 0f
    private var shown: List<Mesh>? = null
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            queueEvent { renderer.zoom = (renderer.zoom / detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM) }
            requestRender()
            return true
        }
    })

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    /** Zooms by [factor] (> 1 moves closer) from the +/- buttons. */
    fun zoomBy(factor: Float) {
        queueEvent { renderer.zoom = (renderer.zoom / factor).coerceIn(MIN_ZOOM, MAX_ZOOM) }
        requestRender()
    }

    /** Back to the default angle and distance. */
    fun resetView() {
        queueEvent { renderer.yaw = 0.6f; renderer.pitch = 0.8f; renderer.zoom = 1f }
        requestRender()
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            zoomBy(if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0) 1.15f else 1f / 1.15f)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    /** Replaces the scene. */
    fun show(meshes: List<Mesh>, width: Float, depth: Float) {
        if (meshes === shown) return
        shown = meshes
        queueEvent { renderer.setScene(meshes, width, depth) }
        requestRender()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        pinch.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount == 1 && !pinch.isInProgress) {
            val dx = event.x - lastX
            val dy = event.y - lastY
            queueEvent {
                renderer.yaw += dx * 0.01f
                renderer.pitch = (renderer.pitch + dy * 0.01f).coerceIn(-1.5f, 1.5f)
            }
            requestRender()
        }
        lastX = event.x
        lastY = event.y
        return true
    }
}

private const val MIN_ZOOM = 0.05f
private const val MAX_ZOOM = 8f

private class BoardRenderer : GLSurfaceView.Renderer {
    var yaw = 0.6f
    var pitch = 0.8f
    var zoom = 1f
    private var scene: List<Pair<FloatBuffer, Mesh>> = emptyList()
    private var width = 100f
    private var depth = 80f
    private var aspect = 1f
    private var program = 0

    fun setScene(meshes: List<Mesh>, w: Float, d: Float) {
        width = w
        depth = d
        scene = meshes.filter { it.vertexCount > 0 }.map { m ->
            val buffer = ByteBuffer.allocateDirect(m.data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buffer.put(m.data).position(0)
            buffer to m
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, shader(GLES30.GL_VERTEX_SHADER, VERTEX))
        GLES30.glAttachShader(program, shader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT))
        GLES30.glLinkProgram(program)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glClearColor(0.08f, 0.09f, 0.11f, 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        GLES30.glViewport(0, 0, w, h)
        aspect = w.toFloat() / max(h, 1)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(program)
        val radius = max(width, depth) * 1.6f * zoom
        val cx = width / 2
        val cz = depth / 2
        val view = FloatArray(16)
        val projection = FloatArray(16)
        val mvp = FloatArray(16)
        Matrix.setLookAtM(view, 0, cx + radius * cos(pitch) * sin(yaw), radius * sin(pitch),
            cz + radius * cos(pitch) * cos(yaw), cx, 0f, cz, 0f, 1f, 0f)
        Matrix.perspectiveM(projection, 0, 40f, aspect, max(0.05f, radius * 0.02f), radius * 6)
        Matrix.multiplyMM(mvp, 0, projection, 0, view, 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uMvp"), 1, false, mvp, 0)
        val color = GLES30.glGetUniformLocation(program, "uColor")
        val specular = GLES30.glGetUniformLocation(program, "uSpec")
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        for ((buffer, mesh) in scene) {
            GLES30.glUniform1f(specular, specularOf(mesh.rgb))
            GLES30.glUniform3f(color, (mesh.rgb shr 16 and 255) / 255f, (mesh.rgb shr 8 and 255) / 255f, (mesh.rgb and 255) / 255f)
            buffer.position(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, buffer)
            buffer.position(3)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, buffer)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.vertexCount)
        }
    }

    private fun shader(type: Int, source: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, source)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { GLES30.glGetShaderInfoLog(id) }
        return id
    }

    /** Shiny for bare metal and gold, faint for plastic. */
    private fun specularOf(rgb: Int): Float {
        val r = rgb shr 16 and 255; val g = rgb shr 8 and 255; val b = rgb and 255
        val grey = minOf(r, g, b) > 0xA0 && maxOf(r, g, b) - minOf(r, g, b) < 0x28
        val gold = r > 0xC0 && g > 0x90 && b < 0x70
        return if (grey || gold) 0.7f else 0.12f
    }

    private companion object {
        const val VERTEX = """#version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNormal;
            uniform mat4 uMvp;
            out vec3 vNormal;
            void main() { vNormal = aNormal; gl_Position = uMvp * vec4(aPos, 1.0); }"""
        const val FRAGMENT = """#version 300 es
            precision mediump float;
            in vec3 vNormal;
            uniform vec3 uColor;
            uniform float uSpec;
            out vec4 color;
            void main() {
                vec3 n = normalize(vNormal);
                float key = abs(dot(n, normalize(vec3(0.4, 1.0, 0.3))));
                float fill = abs(dot(n, normalize(vec3(-0.6, 0.3, -0.7)))) * 0.25;
                vec3 h = normalize(vec3(0.4, 1.0, 0.3) + vec3(0.0, 0.6, 1.0));
                float spec = pow(abs(dot(n, h)), 28.0) * uSpec;
                vec3 base = uColor * (0.30 + 0.62 * key + fill);
                color = vec4(base + vec3(spec), 1.0);
            }"""
    }
}
