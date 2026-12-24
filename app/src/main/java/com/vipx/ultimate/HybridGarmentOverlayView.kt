package com.vipx.ultimate

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.view.View
import android.widget.FrameLayout

/** GLES3 surface configured for transparent, consent-based screen overlays. */
internal class Vipx3DOverlaySurface(context: Context) : GLSurfaceView(context) {
    private val sceneRenderer = Vipx3DRenderer()

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(sceneRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        visibility = View.INVISIBLE
    }

    fun showScene(meshes: List<TriangleMesh3D>, colorHex: String, style: SheerGarmentStyle) {
        sceneRenderer.setAppearance(colorHex, style)
        sceneRenderer.submitScene(meshes)
        visibility = if (meshes.isEmpty()) View.INVISIBLE else View.VISIBLE
        requestRender()
    }

    fun clearScene() {
        sceneRenderer.submitScene(emptyList())
        requestRender()
        visibility = View.INVISIBLE
    }
}

/** Keeps the existing 2D renderer as a fallback when a 3D pose is unavailable. */
internal class HybridGarmentOverlayView(context: Context) : FrameLayout(context) {
    private val legacy = ScreenGarmentOverlayView(context)
    private val threeD = Vipx3DOverlaySurface(context)
    private val clothRuntime = Vipx3DClothRuntime()
    private val motionTracker = PoseMotionEventTracker()

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        addView(legacy, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(threeD, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        threeD.visibility = View.INVISIBLE
    }

    fun update2D(
        vertices: FloatArray,
        colorHex: String,
        style: SheerGarmentStyle,
        contour: FloatArray?,
        legs: List<FloatArray>
    ) {
        threeD.clearScene()
        clothRuntime.reset()
        motionTracker.reset()
        legacy.visibility = View.VISIBLE
        legacy.update(vertices, colorHex, style, contour, legs)
    }

    fun update3D(rig: ArticulatedRig3D, colorHex: String, style: SheerGarmentStyle, lining: LiningCoverage) {
        val motion = motionTracker.update(rig)
        val scene = runCatching { Vipx3DSceneBuilder.build(rig) }.getOrNull()
        val clothMeshes = runCatching { clothRuntime.update(rig, motion.event) }.getOrDefault(emptyList())
        val bodyOccluders = scene?.bodyCollisionMeshes.orEmpty().map {
            it.copy(sourceBone = "occluder-" + it.sourceBone)
        }
        val garmentMeshes = bodyOccluders + GarmentLiningGeometry.apply(scene?.garmentMeshes.orEmpty() + clothMeshes, lining)
        if (garmentMeshes.isNotEmpty()) {
            legacy.visibility = View.INVISIBLE
            threeD.showScene(garmentMeshes, colorHex, style)
        } else {
            threeD.clearScene()
        }
    }

    fun clear() {
        legacy.clear()
        clothRuntime.reset()
        motionTracker.reset()
        threeD.clearScene()
    }

    override fun onDetachedFromWindow() {
        threeD.onPause()
        super.onDetachedFromWindow()
    }
}
