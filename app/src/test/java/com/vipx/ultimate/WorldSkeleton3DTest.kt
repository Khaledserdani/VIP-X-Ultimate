package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class WorldSkeleton3DTest {
    @Test fun boneVolumeHasRealDepthAndValidTriangleIndices() {
        val mesh = BodyVolumeMeshBuilder3D.buildBone(
            Vec3(-0.1, 0.0, -0.2), Vec3(0.1, 0.8, 0.25), 0.06, "test-arm", 12
        )
        assertNotNull(mesh)
        assertTrue(mesh!!.validate().isEmpty())
        assertEquals(26, mesh.vertices.size)
        assertEquals(48, mesh.triangles.size)
        assertTrue(mesh.vertices.map { it.z }.distinct().size > 2)
    }

    @Test fun uprightTorsoUsesHorizontalWidthAndFrontBackDepthAxes() {
        val mesh = BodyVolumeMeshBuilder3D.buildTorso(
            listOf(
                TorsoCrossSection3D(Vec3(0.0, -0.3, 0.0), 0.20, 0.08),
                TorsoCrossSection3D(Vec3(0.0, 0.3, 0.0), 0.20, 0.08)
            ),
            radialSegments = 24
        )!!
        val ring = mesh.vertices.take(24)
        val widthX = ring.maxOf { it.x } - ring.minOf { it.x }
        val depthZ = ring.maxOf { it.z } - ring.minOf { it.z }
        assertEquals(0.40, widthX, 0.015)
        assertEquals(0.16, depthZ, 0.015)
    }

    @Test fun jointShellIsAValidClosedThreeDimensionalVolume() {
        val mesh = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.1, 0.2, -0.1), 0.08, "elbow-shell", 8, 12
        )
        assertNotNull(mesh)
        assertTrue(mesh!!.validate().isEmpty())
        assertEquals(86, mesh.vertices.size)
        assertEquals(168, mesh.triangles.size)
        assertTrue(mesh.vertices.map { it.x }.distinct().size > 4)
        assertTrue(mesh.vertices.map { it.y }.distinct().size > 4)
        assertTrue(mesh.vertices.map { it.z }.distinct().size > 4)
    }

    @Test fun rigRejectsMissingJointsAndZeroLengthBones() {
        val missing = ArticulatedRig3D(
            joints = mapOf("hip" to RigJoint3D("hip", Vec3(0.0, 0.0, 0.0), 0.9,
                RigDataOrigin.MONOCULAR_ESTIMATE)),
            bones = listOf(RigBone3D("leg", "hip", "knee", 0.05)),
            timestampNanos = 1L
        )
        assertTrue(missing.validate().any { it.contains("missing child") })

        val zero = ArticulatedRig3D(
            joints = mapOf(
                "a" to RigJoint3D("a", Vec3(0.0, 0.0, 0.0), 1.0, RigDataOrigin.DEPTH_SENSOR),
                "b" to RigJoint3D("b", Vec3(0.0, 0.0, 0.0), 1.0, RigDataOrigin.DEPTH_SENSOR)
            ),
            bones = listOf(RigBone3D("zero", "a", "b", 0.05)),
            timestampNanos = 2L
        )
        assertTrue(zero.validate().any { it.contains("zero-length") })
    }

    @Test fun buildsMultipleVolumetricPartsFromAnArticulatedRig() {
        val joints = listOf(
            RigJoint3D("pelvis", Vec3(0.0, 0.0, 0.0), 0.95, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("chest", Vec3(0.0, 0.45, 0.02), 0.95, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("neck", Vec3(0.0, 0.62, 0.02), 0.9, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("leftShoulder", Vec3(-0.2, 0.43, 0.0), 0.9, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("leftElbow", Vec3(-0.36, 0.22, 0.04), 0.9, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("leftWrist", Vec3(-0.42, 0.02, 0.08), 0.9, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("rightShoulder", Vec3(0.2, 0.43, 0.0), 0.9, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("rightElbow", Vec3(0.36, 0.22, 0.04), 0.9, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("rightWrist", Vec3(0.42, 0.02, 0.08), 0.9, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("leftHip", Vec3(-0.12, -0.04, 0.0), 0.95, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("leftKnee", Vec3(-0.13, -0.45, 0.03), 0.95, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("leftAnkle", Vec3(-0.14, -0.82, 0.05), 0.95, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("rightHip", Vec3(0.12, -0.04, 0.0), 0.95, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("rightKnee", Vec3(0.13, -0.45, -0.03), 0.95, RigDataOrigin.DEPTH_SENSOR),
            RigJoint3D("rightAnkle", Vec3(0.14, -0.82, -0.05), 0.95, RigDataOrigin.DEPTH_SENSOR)
        ).associateBy { it.name }
        val bones = ArticulatedRig3D.humanBoneLayout
        val rig = ArticulatedRig3D(joints, bones, 10L)
        assertTrue(rig.validate().toString(), rig.validate().isEmpty())
        val meshes = BodyVolumeMeshBuilder3D.buildRig(rig, 10)
        assertEquals(bones.size, meshes.size)
        assertTrue(meshes.all { it.validate().isEmpty() && it.estimatedGeometry })
    }

    @Test fun torsoAndGarmentAreSeparateClosedThreeDimensionalMeshes() {
        val sections = listOf(
            TorsoCrossSection3D(Vec3(0.0, -0.25, 0.0), 0.16, 0.11),
            TorsoCrossSection3D(Vec3(0.0, 0.0, 0.0), 0.19, 0.12),
            TorsoCrossSection3D(Vec3(0.0, 0.28, 0.0), 0.22, 0.13)
        )
        val body = BodyVolumeMeshBuilder3D.buildTorso(sections, 16)!!
        val garment = BodyVolumeMeshBuilder3D.buildTorso(sections, 16, 0.018)!!
        assertTrue(body.validate().isEmpty())
        assertTrue(garment.validate().isEmpty())
        assertEquals("torso", body.sourceBone)
        assertEquals("garment-shell", garment.sourceBone)
        assertTrue(body.vertices.zip(garment.vertices).all { (inner, outer) ->
            outer.z.isFinite() && inner.z.isFinite()
        })
        assertTrue(garment.vertices.indices.any { i ->
            val inner = body.vertices[i]
            val outer = garment.vertices[i]
            kotlin.math.abs(outer.x - inner.x) > 1e-6 ||
                kotlin.math.abs(outer.z - inner.z) > 1e-6
        })
    }

    @Test fun rejectsInvalidGeometryParameters() {
        assertNull(BodyVolumeMeshBuilder3D.buildBone(
            Vec3(0.0, 0.0, 0.0), Vec3(0.0, 0.0, 0.0), 0.1, "zero"
        ))
        assertNull(BodyVolumeMeshBuilder3D.buildBone(
            Vec3(0.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), -0.1, "negative"
        ))
    }
}
