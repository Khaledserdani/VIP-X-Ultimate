package com.vipx.ultimate

/** Body proxy is retained for fitting/collision; only garment meshes are rendered over the source frame. */
internal data class Vipx3DScene(
    val bodyCollisionMeshes: List<TriangleMesh3D>,
    val garmentMeshes: List<TriangleMesh3D>
)

/** Track the garment shell over the source frame without adding an artificial full-body coverage layer. */
internal object Vipx3DSceneBuilder {
    fun build(rig: ArticulatedRig3D, garmentEase: Double = 0.018): Vipx3DScene {
        require(rig.validate().isEmpty())
        require(garmentEase.isFinite() && garmentEase >= 0.0)
        val body = BodyVolumeMeshBuilder3D.buildRig(rig).toMutableList()
        val pelvis = rig.joints.getValue("pelvis").position
        val chest = rig.joints.getValue("chest").position
        val leftShoulder = rig.joints.getValue("leftShoulder").position
        val rightShoulder = rig.joints.getValue("rightShoulder").position
        val leftHip = rig.joints.getValue("leftHip").position
        val rightHip = rig.joints.getValue("rightHip").position
        val shoulderHalfWidth = ((rightShoulder - leftShoulder).length() * 0.5).coerceAtLeast(0.055)
        val hipHalfWidth = ((rightHip - leftHip).length() * 0.5).coerceAtLeast(0.055)
        val sections = (0..4).map { step ->
            val t = step / 4.0
            val center = pelvis + (chest - pelvis) * t
            val halfWidth = hipHalfWidth + (shoulderHalfWidth - hipHalfWidth) * t
            TorsoCrossSection3D(center, halfWidth, halfWidth * 0.34)
        }
        BodyVolumeMeshBuilder3D.buildTorso(sections, 24)?.let(body::add)
        val garment = mutableListOf<TriangleMesh3D>()

        // Do not synthesize a full-body opaque layer: the original captured frame remains visible
        // wherever the selected translucent garment allows it. No body/skin reconstruction occurs.

        // The outer fabric follows the same rig but is rendered with a sheer alpha and pattern.
        rig.bones.forEach { bone ->
            val a = rig.joints.getValue(bone.parentJoint).position
            val b = rig.joints.getValue(bone.childJoint).position
            BodyVolumeMeshBuilder3D.buildBone(a, b, bone.radiusMetres + garmentEase, "garment-" + bone.name, 16)?.let(garment::add)
        }
        rig.joints.values.forEach { joint ->
            val radius = rig.bones.filter { it.parentJoint == joint.name || it.childJoint == joint.name }
                .maxOfOrNull { it.radiusMetres } ?: 0.045
            BodyVolumeMeshBuilder3D.buildSphere(joint.position, radius + garmentEase,
                "garment-joint-" + joint.name, 8, 12)?.let(garment::add)
        }
        BodyVolumeMeshBuilder3D.buildTorso(sections, 24, garmentEase, "garment-shell")?.let(garment::add)
        return Vipx3DScene(body, garment)
    }

    /** Compose one canonical mesh list for both the in-app preview and floating overlay. */
    fun composeOverlayMeshes(
        scene: Vipx3DScene?,
        clothMeshes: List<TriangleMesh3D>,
        coverage: LiningCoverage
    ): List<TriangleMesh3D> {
        val bodyOccluders = scene?.bodyCollisionMeshes.orEmpty().map {
            it.copy(sourceBone = "occluder-" + it.sourceBone)
        }
        return bodyOccluders + GarmentLiningGeometry.apply(
            scene?.garmentMeshes.orEmpty() + clothMeshes,
            coverage
        )
    }
}
