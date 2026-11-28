package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class BodySurfaceMesh3DAdapterTest {
    private fun rig(): ArticulatedRig3D {
        val positions = mapOf(
            "pelvis" to Vec3(0.0, 0.0, 0.0),
            "chest" to Vec3(0.0, 0.48, 0.0),
            "neck" to Vec3(0.0, 0.62, 0.0),
            "leftShoulder" to Vec3(-0.20, 0.44, 0.0),
            "leftElbow" to Vec3(-0.34, 0.24, 0.02),
            "leftWrist" to Vec3(-0.42, 0.05, 0.03),
            "rightShoulder" to Vec3(0.20, 0.44, 0.0),
            "rightElbow" to Vec3(0.34, 0.24, -0.02),
            "rightWrist" to Vec3(0.42, 0.05, -0.03),
            "leftHip" to Vec3(-0.12, -0.02, 0.0),
            "leftKnee" to Vec3(-0.13, -0.42, 0.02),
            "leftAnkle" to Vec3(-0.14, -0.82, 0.03),
            "rightHip" to Vec3(0.12, -0.02, 0.0),
            "rightKnee" to Vec3(0.13, -0.42, -0.02),
            "rightAnkle" to Vec3(0.14, -0.82, -0.03)
        )
        val joints = positions.mapValues { (name, position) ->
            RigJoint3D(name, position, 0.98, RigDataOrigin.DEPTH_SENSOR)
        }
        return ArticulatedRig3D(joints, ArticulatedRig3D.humanBoneLayout, 100L)
    }

    private fun calibratedProfile() = BodyMorphologyProfile(
        chestCircumferenceCm = 96.0,
        underChestCircumferenceCm = 82.0,
        waistCircumferenceCm = 78.0,
        abdomenCircumferenceCm = 88.0,
        hipCircumferenceCm = 102.0,
        chestDepthCm = 24.0,
        underChestDepthCm = 21.0,
        waistDepthCm = 22.0,
        abdomenDepthCm = 25.0,
        hipDepthCm = 27.0,
        measurementSource = MeasurementSource.CALIBRATED_TAPE,
        confidence = 0.92
    )

    @Test fun calibratedProfileProducesClosedThreeDimensionalTorsoInRigSpace() {
        val mesh = BodySurfaceMesh3DAdapter.build(rig(), calibratedProfile())
        assertNotNull(mesh)
        assertEquals("measured-torso", mesh!!.sourceBone)
        assertFalse(mesh.estimatedGeometry)
        assertEquals(122, mesh.vertices.size)
        assertTrue(mesh.validate().isEmpty())
        assertTrue(mesh.vertices.map { it.x }.distinct().size > 8)
        assertTrue(mesh.vertices.map { it.y }.distinct().size > 3)
        assertTrue(mesh.vertices.map { it.z }.distinct().size > 8)
        val edgeUse = mutableMapOf<Pair<Int, Int>, Int>()
        mesh.triangles.forEach { face ->
            for (i in 0..2) {
                val a = face[i]
                val b = face[(i + 1) % 3]
                val key = if (a < b) a to b else b to a
                edgeUse[key] = (edgeUse[key] ?: 0) + 1
            }
        }
        assertTrue(edgeUse.values.all { it == 2 })
    }

    @Test fun sceneBuilderPrefersMeasuredTorsoAndKeepsGarmentSeparate() {
        val scene = Vipx3DSceneBuilder.build(rig(), bodyProfile = calibratedProfile())
        assertTrue(scene.bodyCollisionMeshes.any { it.sourceBone == "measured-torso" })
        assertFalse(scene.bodyCollisionMeshes.any { it.sourceBone == "torso" })
        assertTrue(scene.garmentMeshes.none { it.sourceBone == "measured-torso" })
        assertTrue(scene.garmentMeshes.any { it.sourceBone == "garment-shell" })
    }

    @Test fun incompleteMeasurementsDoNotMasqueradeAsARealBodySurface() {
        val incomplete = BodyMorphologyProfile(
            chestCircumferenceCm = 96.0,
            chestDepthCm = 24.0,
            measurementSource = MeasurementSource.CALIBRATED_TAPE,
            confidence = 0.9
        )
        assertNull(BodySurfaceMesh3DAdapter.build(rig(), incomplete))
    }
}
