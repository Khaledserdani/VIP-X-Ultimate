package com.vipx.ultimate

import android.graphics.Color as AndroidColor
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sqrt

/**
 * OpenGL ES 3.0 depth-buffered renderer for actual XYZ triangle meshes.
 * The clear alpha is zero so the same renderer can be hosted in an in-app
 * preview or a consent-based transparent overlay surface.
 */
internal class Vipx3DRenderer : GLSurfaceView.Renderer {
    @Volatile private var sceneMeshes: List<TriangleMesh3D> = emptyList()
    @Volatile private var sceneRevision: Long = 0L
    private var uploadedRevision: Long = -1L
    private val gpuMeshes = mutableListOf<GpuMesh>()
    private var program = 0
    private var positionLocation = -1
    private var normalLocation = -1
    private var mvpLocation = -1
    private var colorLocation = -1
    private var styleLocation = -1
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)
    @Volatile private var garmentColor = floatArrayOf(1f, 1f, 1f, 0.94f)
    @Volatile private var fabricStyle = SheerGarmentStyle.CHIFFON_OVERLAY

    fun setAppearance(colorHex: String, style: SheerGarmentStyle) {
        val parsed = runCatching { AndroidColor.parseColor(colorHex) }.getOrDefault(AndroidColor.WHITE)
        garmentColor = floatArrayOf(
            AndroidColor.red(parsed) / 255f,
            AndroidColor.green(parsed) / 255f,
            AndroidColor.blue(parsed) / 255f,
            0.94f
        )
        fabricStyle = style
    }

    fun submitScene(meshes: List<TriangleMesh3D>) {
        require(meshes.all { it.validate().isEmpty() })
        sceneMeshes = meshes.toList()
        sceneRevision++
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        program = linkProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionLocation = GLES30.glGetAttribLocation(program, "aPosition")
        normalLocation = GLES30.glGetAttribLocation(program, "aNormal")
        mvpLocation = GLES30.glGetUniformLocation(program, "uMvp")
        colorLocation = GLES30.glGetUniformLocation(program, "uColor")
        styleLocation = GLES30.glGetUniformLocation(program, "uStyle")
        rebuildGpuMeshes()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        // Keep X/Y world units square on every preview aspect ratio.
        // Expanding the longer axis avoids stretching the tracked body on phones.
        val safeHeight = height.coerceAtLeast(1)
        val aspect = width.coerceAtLeast(1).toFloat() / safeHeight.toFloat()
        val halfWidth = if (aspect >= 1f) aspect else 1f
        val halfHeight = if (aspect >= 1f) 1f else 1f / aspect
        Matrix.orthoM(
            projection, 0,
            -halfWidth, halfWidth, -halfHeight, halfHeight,
            0.05f, 20f
        )
        Matrix.setLookAtM(view, 0, 0f, 0.0f, 2.8f, 0f, 0f, 0f, 0f, 1f, 0f)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (uploadedRevision != sceneRevision) rebuildGpuMeshes()
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (program == 0) return
        GLES30.glUseProgram(program)
        Matrix.multiplyMM(mvp, 0, projection, 0, view, 0)
        GLES30.glUniformMatrix4fv(mvpLocation, 1, false, mvp, 0)
        gpuMeshes.forEach { mesh ->
            mesh.positions.position(0)
            mesh.normals.position(0)
            mesh.indices.position(0)
            GLES30.glEnableVertexAttribArray(positionLocation)
            GLES30.glVertexAttribPointer(positionLocation, 3, GLES30.GL_FLOAT, false, 0, mesh.positions)
            GLES30.glEnableVertexAttribArray(normalLocation)
            GLES30.glVertexAttribPointer(normalLocation, 3, GLES30.GL_FLOAT, false, 0, mesh.normals)
            val material = garmentColor.copyOf()
            val isBodyOccluder = mesh.sourceBone.startsWith("occluder-")
            val isOpaqueLining = mesh.sourceBone.startsWith("lining-")
            material[3] = when {
                isBodyOccluder -> 0.0f
                isOpaqueLining -> 1.0f
                else -> 0.34f
            }
            GLES30.glUniform4fv(colorLocation, 1, material, 0)
            GLES30.glUniform1i(styleLocation, if (isOpaqueLining || isBodyOccluder) 0 else fabricStyle.ordinal)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, mesh.indices)
            GLES30.glDisableVertexAttribArray(positionLocation)
            GLES30.glDisableVertexAttribArray(normalLocation)
        }
    }

    private fun rebuildGpuMeshes() {
        gpuMeshes.clear()
        val snapshot = sceneMeshes
        val revision = sceneRevision
        snapshot.forEach { sourceMesh ->
            val chunks = Vipx3DMeshChunker.split(sourceMesh) ?: return@forEach
            chunks.forEach { mesh ->
            val positions = FloatArray(mesh.vertices.size * 3)
            mesh.vertices.forEachIndexed { i, p ->
                positions[i * 3] = p.x.toFloat()
                positions[i * 3 + 1] = p.y.toFloat()
                positions[i * 3 + 2] = p.z.toFloat()
            }
            val normalSums = Array(mesh.vertices.size) { Vec3(0.0, 0.0, 0.0) }
            mesh.triangles.forEach { face ->
                val a = mesh.vertices[face[0]]
                val b = mesh.vertices[face[1]]
                val c = mesh.vertices[face[2]]
                val normal = (b - a).cross(c - a)
                for (vertex in face) normalSums[vertex] = normalSums[vertex] + normal
            }
            val normals = FloatArray(mesh.vertices.size * 3)
            normalSums.forEachIndexed { i, n ->
                val length = sqrt(n.dot(n)).coerceAtLeast(1e-9)
                normals[i * 3] = (n.x / length).toFloat()
                normals[i * 3 + 1] = (n.y / length).toFloat()
                normals[i * 3 + 2] = (n.z / length).toFloat()
            }
            val indices = ShortArray(mesh.triangles.size * 3)
            mesh.triangles.forEachIndexed { i, face ->
                indices[i * 3] = face[0].toShort()
                indices[i * 3 + 1] = face[1].toShort()
                indices[i * 3 + 2] = face[2].toShort()
            }
            gpuMeshes += GpuMesh(floatBuffer(positions), floatBuffer(normals),
                shortBuffer(indices), indices.size, mesh.sourceBone)
            }
        }
        uploadedRevision = revision
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply { put(values); position(0) }

    private fun shortBuffer(values: ShortArray): ShortBuffer =
        ByteBuffer.allocateDirect(values.size * 2).order(ByteOrder.nativeOrder())
            .asShortBuffer().apply { put(values); position(0) }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES30.GL_TRUE) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            "3D shader compilation failed: $log"
        }
        return shader
    }

    private fun linkProgram(vertex: String, fragment: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertex)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragment)
        val linked = GLES30.glCreateProgram()
        GLES30.glAttachShader(linked, vs)
        GLES30.glAttachShader(linked, fs)
        GLES30.glLinkProgram(linked)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        val status = IntArray(1)
        GLES30.glGetProgramiv(linked, GLES30.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES30.GL_TRUE) {
            val log = GLES30.glGetProgramInfoLog(linked)
            GLES30.glDeleteProgram(linked)
            "3D shader link failed: $log"
        }
        return linked
    }

    private data class GpuMesh(
        val positions: FloatBuffer,
        val normals: FloatBuffer,
        val indices: ShortBuffer,
        val indexCount: Int,
        val sourceBone: String
    )

    private companion object {
        const val VERTEX_SHADER = """
            #version 300 es
            in vec3 aPosition;
            in vec3 aNormal;
            uniform mat4 uMvp;
            out float vLight;
            void main() {
                vec3 n = normalize(aNormal);
                vec3 lightDir = normalize(vec3(-0.35, 0.65, 0.68));
                vLight = 0.28 + 0.72 * max(dot(n, lightDir), 0.0);
                gl_Position = uMvp * vec4(aPosition, 1.0);
            }
        """
        const val FRAGMENT_SHADER = """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            uniform int uStyle;
            in float vLight;
            out vec4 outColor;
            void main() {
                vec2 cell = gl_FragCoord.xy * 0.075;
                float weave = 0.0;
                if (uStyle == 1 || uStyle == 4) {
                    weave = step(0.82, fract(cell.x + cell.y)) * 0.10;
                } else if (uStyle == 2) {
                    weave = step(0.88, fract(cell.x * 0.5)) * step(0.88, fract(cell.y * 0.5)) * 0.18;
                } else if (uStyle == 3) {
                    weave = step(0.90, fract(cell.x)) * 0.08;
                }
                vec3 fabric = uColor.rgb * (1.0 - weave) + vec3(1.0) * weave;
                outColor = vec4(fabric * vLight, uColor.a);
            }
        """
    }
}
