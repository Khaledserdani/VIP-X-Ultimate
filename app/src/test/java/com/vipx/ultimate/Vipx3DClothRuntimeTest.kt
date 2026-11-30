package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class Vipx3DClothRuntimeTest {
    private fun rig(timestamp: Long, shiftX: Double = 0.0): ArticulatedRig3D {
        fun joint(name: String, x: Double, y: Double, z: Double = 0.0) =
            RigJoint3D(name, Vec3(x + shiftX, y, z), 0.95, RigDataOrigin.MONOCULAR_ESTIMATE)
        val joints = listOf(
            joint("pelvis", 0.0, -0.25),
            joint("chest", 0.0, 0.35),
            joint("neck", 0.0, 0.48),
            joint("leftShoulder", -0.24, 0.34),
            joint("rightShoulder", 0.24, 0.34),
            joint("leftElbow", -0.36, 0.12),
            joint("leftWrist", -0.42, -0.04),
            joint("rightElbow", 0.36, 0.12),
            joint("rightWrist", 0.42, -0.04),
            joint("leftHip", -0.14, -0.27),
            joint("leftKnee", -0.15, -0.60),
            joint("leftAnkle", -0.16, -0.90),
            joint("rightHip", 0.14, -0.27),
            joint("rightKnee", 0.15, -0.60),
            joint("rightAnkle", 0.16, -0.90)
        ).associateBy { it.name }
        return ArticulatedRig3D(joints, ArticulatedRig3D.humanBoneLayout, timestamp)
    }

    @Test fun createsTorsoAndLimbThreeDimensionalClothPanels() {
        val runtime = Vipx3DClothRuntime(rows = 10, columns = 12)
        val panels = runtime.update(rig(100_000_000L))
        assertEquals(10, panels.size)
        assertEquals("garment-cloth-front", panels[0].sourceBone)
        assertEquals("garment-cloth-back", panels[1].sourceBone)
        assertTrue(panels.all { it.validate().isEmpty() })
        assertEquals(120, panels[0].vertices.size)
        assertEquals(198, panels[0].triangles.size)
    }

    @Test fun createsIndependentWrappedClothForBothArmsAndBothLegs() {
        val runtime = Vipx3DClothRuntime(rows = 8, columns = 12)
        val meshes = runtime.update(rig(100_000_000L))
        val limbMeshes = meshes.filter { it.sourceBone.startsWith("garment-cloth-") &&
            it.sourceBone !in setOf("garment-cloth-front", "garment-cloth-back") }
        assertEquals(8, limbMeshes.size)
        val expected = setOf(
            "garment-cloth-leftUpperArm", "garment-cloth-leftForearm",
            "garment-cloth-rightUpperArm", "garment-cloth-rightForearm",
            "garment-cloth-leftThigh", "garment-cloth-leftCalf",
            "garment-cloth-rightThigh", "garment-cloth-rightCalf"
        )
        assertEquals(expected, limbMeshes.map { it.sourceBone }.toSet())
        limbMeshes.forEach { mesh ->
            assertTrue(mesh.validate().isEmpty())
            assertEquals(8 * 12, mesh.vertices.size)
            assertEquals(7 * 12 * 2, mesh.triangles.size)
            assertTrue(mesh.vertices.map { it.z }.distinct().size > 2)
        }
    }

    @Test fun preservesClothStateAcrossTrackedFramesAndFollowsBodyMotion() {
        val runtime = Vipx3DClothRuntime()
        val first = runtime.update(rig(100_000_000L))
        val second = runtime.update(rig(133_000_000L, shiftX = 0.08))
        assertEquals(10, second.size)
        assertTrue(second.all { it.validate().isEmpty() })
        assertNotEquals(first[0].vertices[0].x, second[0].vertices[0].x, 1e-6)
        assertTrue(second.flatMap { it.vertices }.all { it.isFinite() })
    }

    @Test fun sleeveAndTrouserClothFollowBentElbowAndKneePoses() {
        val runtime = Vipx3DClothRuntime(rows = 8, columns = 12)
        runtime.update(rig(100_000_000L))
        val base = rig(133_000_000L)
        val movedJoints = base.joints.toMutableMap()
        movedJoints["leftElbow"] = movedJoints.getValue("leftElbow").copy(
            position = Vec3(-0.16, 0.08, 0.14)
        )
        movedJoints["leftWrist"] = movedJoints.getValue("leftWrist").copy(
            position = Vec3(-0.03, -0.04, 0.22)
        )
        movedJoints["leftKnee"] = movedJoints.getValue("leftKnee").copy(
            position = Vec3(-0.32, -0.52, 0.12)
        )
        movedJoints["leftAnkle"] = movedJoints.getValue("leftAnkle").copy(
            position = Vec3(-0.48, -0.76, 0.18)
        )
        val bent = runtime.update(base.copy(joints = movedJoints))
        val forearm = bent.single { it.sourceBone == "garment-cloth-leftForearm" }
        val calf = bent.single { it.sourceBone == "garment-cloth-leftCalf" }
        assertTrue(forearm.validate().isEmpty())
        assertTrue(calf.validate().isEmpty())
        assertTrue(forearm.vertices.all { it.isFinite() })
        assertTrue(calf.vertices.all { it.isFinite() })
    }

    @Test fun keepsLowerHemAttachedToPelvisInsteadOfDroopingAway() {
        val runtime = Vipx3DClothRuntime(rows = 8, columns = 10)
        val panel = runtime.update(rig(100_000_000L)).first()
        val bottomRowStart = (8 - 1) * 10
        val hem = panel.vertices.drop(bottomRowStart)
        assertEquals(10, hem.size)
        hem.forEach { assertEquals(-0.25, it.y, 1e-6) }
    }

    @Test fun jumpAndFallEventsChangeClothDynamics() {
        val pose = rig(100_000_000L)
        val standing = Vipx3DClothRuntime().update(pose, BodyMotionEvent.STANDING)
        val jumping = Vipx3DClothRuntime().update(pose, BodyMotionEvent.JUMP_ASCENT)
        val falling = Vipx3DClothRuntime().update(pose, BodyMotionEvent.FALLING)
        val interior = 5 * 16 + 7
        assertNotEquals(standing[0].vertices[interior].y, jumping[0].vertices[interior].y, 1e-12)
        assertNotEquals(standing[0].vertices[interior].y, falling[0].vertices[interior].y, 1e-12)
    }

    @Test fun resetStartsFreshClothState() {
        val runtime = Vipx3DClothRuntime()
        val first = runtime.update(rig(100_000_000L))
        runtime.reset()
        val afterReset = runtime.update(rig(100_000_000L))
        assertEquals(first[0].vertices.map { it.x }, afterReset[0].vertices.map { it.x })
        assertEquals(first[0].vertices.map { it.y }, afterReset[0].vertices.map { it.y })
    }
}
