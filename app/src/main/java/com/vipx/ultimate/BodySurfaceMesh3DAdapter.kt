package com.vipx.ultimate

/**
 * Places a measurement-driven torso surface into the tracked rig's local frame.
 * Cross-section dimensions come from the supplied profile; only its pose/orientation
 * is aligned to the current rig. No hidden dimensions are inferred from RGB pixels.
 */
internal object BodySurfaceMesh3DAdapter {
    fun build(rig: ArticulatedRig3D, profile: BodyMorphologyProfile): TriangleMesh3D? {
        if (rig.validate().isNotEmpty()) return null
        val model = BodySurfaceModel.fromMeasurements(profile)
        if (!model.ready) return null
        val surface = BodySurfaceMesh.fromModel(model) ?: return null

        val pelvis = rig.joints["pelvis"]?.position ?: return null
        val chest = rig.joints["chest"]?.position ?: return null
        val leftShoulder = rig.joints["leftShoulder"]?.position ?: return null
        val rightShoulder = rig.joints["rightShoulder"]?.position ?: return null
        val axis = (chest - pelvis).normalized() ?: return null
        val shoulder = rightShoulder - leftShoulder
        val across = (shoulder - axis * shoulder.dot(axis)).normalized() ?: return null
        val depth = across.cross(axis).normalized() ?: return null
        val torsoLength = (chest - pelvis).length()
        if (!torsoLength.isFinite() || torsoLength <= 1e-5) return null

        val vertices = surface.vertices.map { vertex ->
            pelvis +
                across * (vertex.xCm / 100.0) +
                axis * (vertex.yRatio * torsoLength) +
                depth * (vertex.zCm / 100.0)
        }
        val mesh = TriangleMesh3D(
            vertices = vertices,
            triangles = surface.triangles,
            sourceBone = "measured-torso",
            estimatedGeometry = surface.vertices.any {
                it.source != SurfaceSectionSource.CALIBRATED_MEASUREMENT
            }
        )
        return mesh.takeIf { it.validate().isEmpty() }
    }
}
