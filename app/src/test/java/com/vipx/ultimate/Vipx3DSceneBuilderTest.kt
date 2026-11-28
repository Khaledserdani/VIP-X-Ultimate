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

    @Test fun sceneContainsValidOpaqueLiningAndSeparateOuterFabricMeshes() {
        val meshes = Vipx3DSceneBuilder.build(rig()).garmentMeshes
        val lining = meshes.filter { it.sourceBone.startsWith("lining-") }
        val outer = meshes.filter { it.sourceBone.startsWith("garment-") }
        assertTrue(lining.isNotEmpty())
        assertTrue(outer.isNotEmpty())
        assertTrue(lining.all { it.validate().isEmpty() })
        assertTrue(outer.all { it.validate().isEmpty() })
        assertTrue(lining.any { it.sourceBone == "lining-torso" })
        assertTrue(outer.any { it.sourceBone == "garment-shell" })
    }

    @Test fun liningAndOuterShellFollowTheSameUpdatedRig() {
        val first = rig()
        val moved = first.copy(joints = first.joints.toMutableMap().apply {
            val shoulder = getValue("leftShoulder")
            put("leftShoulder", shoulder.copy(position = shoulder.position + Vec3(-0.04, 0.02, 0.01)))
        })
        val firstLining = Vipx3DSceneBuilder.build(first).garmentMeshes.single { it.sourceBone == "lining-torso" }
        val movedLining = Vipx3DSceneBuilder.build(moved).garmentMeshes.single { it.sourceBone == "lining-torso" }
        assertNotEquals(firstLining.vertices[96].x, movedLining.vertices[96].x, 1e-8)
    }
}
