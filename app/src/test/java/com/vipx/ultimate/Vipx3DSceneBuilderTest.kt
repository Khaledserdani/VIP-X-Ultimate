package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class Vipx3DSceneBuilderTest {
    private fun rig(): ArticulatedRig3D {
        fun joint(name: String, x: Double, y: Double, z: Double = 0.0) =
            RigJoint3D(name, Vec3(x, y, z), 0.95, RigDataOrigin.MONOCULAR_ESTIMATE)
        val joints = listOf(
            joint("pelvis", 0.0, -0.25), joint("chest", 0.0, 0.35),
            joint("neck", 0.0, 0.48), joint("leftShoulder", -0.24, 0.34),
            joint("rightShoulder", 0.24, 0.34), joint("leftElbow", -0.36, 0.12),
            joint("leftWrist", -0.42, -0.04), joint("rightElbow", 0.36, 0.12),
            joint("rightWrist", 0.42, -0.04), joint("leftHip", -0.14, -0.27),
            joint("leftKnee", -0.15, -0.60), joint("leftAnkle", -0.16, -0.90),
            joint("rightHip", 0.14, -0.27), joint("rightKnee", 0.15, -0.60),
            joint("rightAnkle", 0.16, -0.90)
        ).associateBy { it.name }
        return ArticulatedRig3D(joints, ArticulatedRig3D.humanBoneLayout, 100_000_000L)
    }

    @Test fun sceneKeepsOriginalSourceVisibleWithoutForcedOpaqueBodyLining() {
        val meshes = Vipx3DSceneBuilder.build(rig()).garmentMeshes
        assertTrue(meshes.none { it.sourceBone.startsWith("lining-") })
        assertTrue(meshes.any { it.sourceBone == "garment-shell" })
        assertTrue(meshes.all { it.validate().isEmpty() })
    }

    @Test fun outerGarmentShellFollowsTheUpdatedTrackedRig() {
        val first = rig()
        val moved = first.copy(joints = first.joints.toMutableMap().apply {
            val shoulder = getValue("leftShoulder")
            put("leftShoulder", shoulder.copy(position = shoulder.position + Vec3(-0.04, 0.02, 0.01)))
        })
        val firstShell = Vipx3DSceneBuilder.build(first).garmentMeshes.single { it.sourceBone == "garment-shell" }
        val movedShell = Vipx3DSceneBuilder.build(moved).garmentMeshes.single { it.sourceBone == "garment-shell" }
        assertNotEquals(firstShell.vertices[96].x, movedShell.vertices[96].x, 1e-8)
    }
    @Test fun canonicalOverlayCompositionKeepsPreviewAndFloatingLayerGeometryTogether() {
        val scene = Vipx3DSceneBuilder.build(rig())
        val torsoCloth = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.12, "garment-cloth-front"
        )!!
        val sleeveCloth = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(-0.2, 0.0, 0.0), 0.06, "garment-cloth-leftUpperArm"
        )!!

        val composed = Vipx3DSceneBuilder.composeOverlayMeshes(
            scene,
            listOf(torsoCloth, sleeveCloth),
            LiningCoverage.OPAQUE_BODY_WITH_SHEER_SLEEVES
        )

        assertEquals(scene.bodyCollisionMeshes.size, composed.count { it.sourceBone.startsWith("occluder-") })
        assertTrue(composed.any { it.sourceBone == "lining-garment-cloth-front" })
        assertFalse(composed.any { it.sourceBone == "lining-garment-cloth-leftUpperArm" })
        assertTrue(composed.any { it.sourceBone == "garment-cloth-front" })
        assertTrue(composed.any { it.sourceBone == "garment-cloth-leftUpperArm" })
        assertTrue(composed.all { it.validate().isEmpty() })
        assertNotNull(Vipx3DGeometryPacker.pack(composed, maxVertices = 12000))
    }

}
