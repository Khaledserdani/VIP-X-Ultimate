package com.vipx.ultimate

/** Body proxy is retained for fitting/collision; only garment meshes are rendered over the source frame. */
internal data class Vipx3DScene(
    val bodyCollisionMeshes: List<TriangleMesh3D>,
    val garmentMeshes: List<TriangleMesh3D>
)

/**
 * Creates distinct body and garment volumes from one tracked 3D pose.
 * Cross-section depth and garment ease are explicit modelling estimates;
 * only joint locations come from the tracked frame.
 */
internal object Vipx3DSceneBuilder {
    fun build(
        rig: ArticulatedRig3D,
        garmentEase: Double = 0.018,
        bodyProfile: BodyMorphologyProfile? = null
    ): Vipx3DScene {
        require(rig.validate().isEmpty())
        require(garmentEase.isFinite() && garmentEase >= 0.0)

        val body = BodyVolumeMeshBuilder3D.buildRig(rig)
            .filterNot { it.sourceBone == "spine" }
            .toMutableList()
        val pelvis = rig.joints.getValue("pelvis").position
        val chest = rig.joints.getValue("chest").position
        val leftShoulder = rig.joints.getValue("leftShoulder").position
        val rightShoulder = rig.joints.getValue("rightShoulder").position
        val leftHip = rig.joints.getValue("leftHip").position
        val rightHip = rig.joints.getValue("rightHip").position
        val shoulderHalfWidth = ((rightShoulder - leftShoulder).length() * 0.5).coerceAtLeast(0.055)
        val hipHalfWidth = ((rightHip - leftHip).length() * 0.5).coerceAtLeast(0.055)
        // Depth is a conservative visual prior, not a measured body circumference.
        val sections = (0..4).map { step ->
            val t = step / 4.0
            val center = pelvis + (chest - pelvis) * t
            val halfWidth = hipHalfWidth + (shoulderHalfWidth - hipHalfWidth) * t
            TorsoCrossSection3D(center, halfWidth, halfWidth * 0.34)
        }
        val measuredTorso = bodyProfile?.let { BodySurfaceMesh3DAdapter.build(rig, it) }
        if (measuredTorso != null) {
            body += measuredTorso
        } else {
            BodyVolumeMeshBuilder3D.buildTorso(sections, 24)?.let(body::add)
        }

        val garment = mutableListOf<TriangleMesh3D>()
        rig.bones.forEach { bone ->
            val a = rig.joints.getValue(bone.parentJoint).position
            val b = rig.joints.getValue(bone.childJoint).position
            BodyVolumeMeshBuilder3D.buildBone(
                a, b, bone.radiusMetres + garmentEase, "garment-${bone.name}", 16
            )?.let(garment::add)
        }
        // Joint caps overlap adjacent limb volumes so bends do not expose open tube ends.
        rig.joints.values.forEach { joint ->
            val connectedRadius = rig.bones
                .filter { it.parentJoint == joint.name || it.childJoint == joint.name }
                .maxOfOrNull { it.radiusMetres } ?: 0.045
            BodyVolumeMeshBuilder3D.buildSphere(
                joint.position, connectedRadius + garmentEase,
                "garment-joint-${joint.name}", 8, 12
            )?.let(garment::add)
        }
        BodyVolumeMeshBuilder3D.buildTorso(sections, 24, garmentEase)?.let(garment::add)
        return Vipx3DScene(body, garment)
    }
}
