package com.vipx.ultimate

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp

/** In-app surface that uses the exact GLES3 renderer used by the cross-app overlay. */
internal class Vipx3DPreviewSurface(context: Context) : GLSurfaceView(context) {
    private val sceneRenderer = Vipx3DRenderer()

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(sceneRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }

    fun showGeometry(vertices: FloatArray?, indices: IntArray?) {
        if (vertices == null || indices == null || vertices.size < 18 ||
            vertices.size % 3 != 0 || indices.size < 3 || indices.size % 3 != 0) {
            sceneRenderer.submitScene(emptyList())
            requestRender()
            return
        }
        val points = vertices.asList().chunked(3).map { Vec3(it[0].toDouble(), it[1].toDouble(), it[2].toDouble()) }
        val faces = indices.asList().chunked(3).map { it.toIntArray() }
        val mesh = TriangleMesh3D(points, faces, "live-garment-preview", estimatedGeometry = true)
        sceneRenderer.submitScene(if (mesh.validate().isEmpty()) listOf(mesh) else emptyList())
        requestRender()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        onResume()
    }

    override fun onDetachedFromWindow() {
        onPause()
        super.onDetachedFromWindow()
    }
}

@Composable
internal fun Vipx3DPreview(vertices: FloatArray?, indices: IntArray?) {
    val geometry = remember(vertices, indices) { vertices to indices }
    AndroidView(
        factory = { context -> Vipx3DPreviewSurface(context) },
        update = { view -> view.showGeometry(geometry.first, geometry.second) },
        modifier = Modifier.fillMaxWidth().height(230.dp)
    )
}
