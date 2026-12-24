package com.vipx.ultimate

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp

internal data class PackedVipx3DGeometry(
    val vertices: FloatArray,
    val triangles: IntArray,
    val liningTriangles: IntArray,
    val outerTriangles: IntArray,
    val occluderTriangles: IntArray
)

/** A 3D overlay is ready only when the in-app renderer has a packed scene too. */
internal object Vipx3DPreviewReadiness {
    fun isReady(
        geometry: PackedVipx3DGeometry?,
        meshes: List<TriangleMesh3D>?,
        hasRig: Boolean
    ): Boolean = geometry != null && !meshes.isNullOrEmpty() && hasRig
}

internal object Vipx3DGeometryPacker {
    /** Pack multiple meshes into one bounded mesh for the renderer and Android broadcast. */
    fun pack(meshes: List<TriangleMesh3D>, maxVertices: Int = 65535): PackedVipx3DGeometry? {
        if (meshes.isEmpty() || meshes.any { it.validate().isNotEmpty() }) return null
        val vertexCount = meshes.sumOf { it.vertices.size }
        val triangleCount = meshes.sumOf { it.triangles.size }
        if (vertexCount !in 6..maxVertices || triangleCount == 0) return null
        val vertices = FloatArray(vertexCount * 3)
        val triangles = IntArray(triangleCount * 3)
        val liningTriangles = ArrayList<Int>()
        val outerTriangles = ArrayList<Int>()
        val occluderTriangles = ArrayList<Int>()
        var vertexCursor = 0
        var triangleCursor = 0
        var vertexBase = 0
        meshes.forEach { mesh ->
            mesh.vertices.forEach { point ->
                vertices[vertexCursor++] = point.x.toFloat()
                vertices[vertexCursor++] = point.y.toFloat()
                vertices[vertexCursor++] = point.z.toFloat()
            }
            mesh.triangles.forEach { face ->
                val target = when {
                    mesh.sourceBone.startsWith("occluder-") -> occluderTriangles
                    mesh.sourceBone.startsWith("lining-") -> liningTriangles
                    else -> outerTriangles
                }
                target += face[0] + vertexBase
                target += face[1] + vertexBase
                target += face[2] + vertexBase
                triangles[triangleCursor++] = face[0] + vertexBase
                triangles[triangleCursor++] = face[1] + vertexBase
                triangles[triangleCursor++] = face[2] + vertexBase
            }
            vertexBase += mesh.vertices.size
        }
        return PackedVipx3DGeometry(vertices, triangles, liningTriangles.toIntArray(), outerTriangles.toIntArray(), occluderTriangles.toIntArray())
    }
}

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

    fun showGeometry(vertices: FloatArray?, indices: IntArray?, liningIndices: IntArray?, outerIndices: IntArray?, occluderIndices: IntArray?, colorHex: String, style: SheerGarmentStyle) {
        sceneRenderer.setAppearance(colorHex, style)
        if (vertices == null || indices == null || vertices.size < 18 ||
            vertices.size % 3 != 0 || indices.size < 3 || indices.size % 3 != 0) {
            sceneRenderer.submitScene(emptyList())
            requestRender()
            return
        }
        val points = ArrayList<Vec3>(vertices.size / 3)
        var vertexIndex = 0
        while (vertexIndex < vertices.size) {
            points += Vec3(
                vertices[vertexIndex].toDouble(),
                vertices[vertexIndex + 1].toDouble(),
                vertices[vertexIndex + 2].toDouble()
            )
            vertexIndex += 3
        }
        fun facesFrom(source: IntArray): List<IntArray> {
            val faces = ArrayList<IntArray>(source.size / 3)
            var index = 0
            while (index + 2 < source.size) {
                faces += intArrayOf(source[index], source[index + 1], source[index + 2])
                index += 3
            }
            return faces
        }
        val meshes = mutableListOf<TriangleMesh3D>()
        if (occluderIndices != null && occluderIndices.isNotEmpty()) {
            val occluder = TriangleMesh3D(points, facesFrom(occluderIndices), "occluder-body", estimatedGeometry = true)
            if (occluder.validate().isEmpty()) meshes += occluder
        }
        if (liningIndices != null && liningIndices.isNotEmpty()) {
            val lining = TriangleMesh3D(points, facesFrom(liningIndices), "lining-inner", estimatedGeometry = true)
            if (lining.validate().isEmpty()) meshes += lining
        }
        val outerFaces = outerIndices?.takeIf { it.isNotEmpty() }?.let(::facesFrom) ?: facesFrom(indices)
        val outer = TriangleMesh3D(points, outerFaces, "garment-outer", estimatedGeometry = true)
        if (outer.validate().isEmpty()) meshes += outer
        sceneRenderer.submitScene(meshes)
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
internal fun Vipx3DPreview(
    vertices: FloatArray?,
    indices: IntArray?,
    colorHex: String,
    style: SheerGarmentStyle,
    liningIndices: IntArray? = null,
    outerIndices: IntArray? = null,
    occluderIndices: IntArray? = null,
    modifier: Modifier = Modifier.fillMaxWidth().height(230.dp)
) {
    val geometry = remember(vertices, indices) { vertices to indices }
    AndroidView(
        factory = { context -> Vipx3DPreviewSurface(context) },
        update = { view -> view.showGeometry(geometry.first, geometry.second, liningIndices, outerIndices, occluderIndices, colorHex, style) },
        modifier = modifier
    )
}
