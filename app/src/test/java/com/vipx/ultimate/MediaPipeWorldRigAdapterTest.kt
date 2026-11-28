package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class MediaPipeWorldRigAdapterTest {
    @Test fun convertsWorldLandmarksIntoEstimated3DRig() {
        val points = MutableList(33) { index ->
            BodyLandmark(index, index * 0.01f, index * 0.02f, index * -0.005f, 0.95f)
        }.toMutableList()
        // Keep the key joints distinct to avoid degenerate bones.
        points[11] = BodyLandmark(11, -0.2f, -0.4f, 0.01f, 0.95f)
        points[12] = BodyLandmark(12, 0.2f, -0.4f, 0.02f, 0.95f)
        points[23] = BodyLandmark(23, -0.12f, 0.0f, 0.0f, 0.95f)
        points[24] = BodyLandmark(24, 0.12f, 0.0f, 0.0f, 0.95f)
        points[13] = BodyLandmark(13, -0.32f, -0.2f, 0.02f, 0.9f)
        points[15] = BodyLandmark(15, -0.4f, 0.0f, 0.03f, 0.9f)
        points[14] = BodyLandmark(14, 0.32f, -0.2f, -0.02f, 0.9f)
        points[16] = BodyLandmark(16, 0.4f, 0.0f, -0.03f, 0.9f)
        points[25] = BodyLandmark(25, -0.13f, 0.4f, 0.02f, 0.9f)
        points[27] = BodyLandmark(27, -0.14f, 0.8f, 0.03f, 0.9f)
        points[31] = BodyLandmark(31, -0.2f, 0.85f, 0.05f, 0.9f)
        points[26] = BodyLandmark(26, 0.13f, 0.4f, -0.02f, 0.9f)
        points[28] = BodyLandmark(28, 0.14f, 0.8f, -0.03f, 0.9f)
        points[32] = BodyLandmark(32, 0.2f, 0.85f, -0.05f, 0.9f)
        val frame = TrackedBodyFrame(
            timestampMs = 1234L, imageWidth = 640, imageHeight = 480,
            imageLandmarks = points, worldLandmarks = points,
            segmentationMaskAvailable = false
        )
        val rig = MediaPipeWorldRigAdapter.from(frame)
        assertNotNull(rig)
        assertTrue(rig!!.validate().toString(), rig.validate().isEmpty())
        assertEquals(RigDataOrigin.MONOCULAR_ESTIMATE, rig.joints.getValue("chest").origin)
        assertTrue(rig.bones.any { it.name == "leftFoot" })
        assertTrue(BodyVolumeMeshBuilder3D.buildRig(rig).isNotEmpty())
    }

    @Test fun sceneBuilderCreatesBodyAndIndependentOuterGarmentMeshes() {
        val points = MutableList(33) { i -> BodyLandmark(i, 0.5f, 0.5f, 0f, 0.9f) }
        points[11] = BodyLandmark(11, 0.38f, 0.25f, -0.02f, 0.95f)
        points[12] = BodyLandmark(12, 0.62f, 0.25f, 0.02f, 0.95f)
        points[23] = BodyLandmark(23, 0.44f, 0.52f, -0.01f, 0.95f)
        points[24] = BodyLandmark(24, 0.56f, 0.52f, 0.01f, 0.95f)
        points[13] = BodyLandmark(13, 0.30f, 0.38f, -0.04f, 0.9f)
        points[15] = BodyLandmark(15, 0.24f, 0.50f, -0.05f, 0.9f)
        points[14] = BodyLandmark(14, 0.70f, 0.38f, 0.04f, 0.9f)
        points[16] = BodyLandmark(16, 0.76f, 0.50f, 0.05f, 0.9f)
        points[25] = BodyLandmark(25, 0.44f, 0.70f, -0.02f, 0.9f)
        points[27] = BodyLandmark(27, 0.43f, 0.88f, -0.03f, 0.9f)
        points[31] = BodyLandmark(31, 0.40f, 0.92f, -0.04f, 0.9f)
        points[26] = BodyLandmark(26, 0.56f, 0.70f, 0.02f, 0.9f)
        points[28] = BodyLandmark(28, 0.57f, 0.88f, 0.03f, 0.9f)
        points[32] = BodyLandmark(32, 0.60f, 0.92f, 0.04f, 0.9f)
        val frame = TrackedBodyFrame(2L, 640, 480, points, points, false)
        val rig = MediaPipeWorldRigAdapter.from(frame)!!
        val scene = Vipx3DSceneBuilder.build(rig)
        assertTrue(scene.bodyCollisionMeshes.size >= rig.bones.size)
        assertTrue(scene.garmentMeshes.size >= rig.bones.size)
        assertTrue(scene.bodyCollisionMeshes.all { it.validate().isEmpty() })
        assertTrue(scene.garmentMeshes.all { it.validate().isEmpty() })
        assertTrue(scene.bodyCollisionMeshes.any { it.sourceBone == "torso" })
        assertTrue(scene.garmentMeshes.any { it.sourceBone == "garment-shell" })
        assertTrue("the render list must contain garment surfaces, not body collision geometry",
            scene.garmentMeshes.none { it.sourceBone == "torso" })
    }

    @Test fun refusesFramesWithoutWorldLandmarksOrReliableCoreJoints() {
        val empty = TrackedBodyFrame(1L, 10, 10, emptyList(), emptyList(), false)
        assertNull(MediaPipeWorldRigAdapter.from(empty))
        val points = MutableList(33) { i -> BodyLandmark(i, 0f, 0f, 0f, 0.9f) }
        val frame = TrackedBodyFrame(1L, 10, 10, points, points, false)
        // All points collapse to one coordinate, so every derived bone is degenerate.
        assertNull(MediaPipeWorldRigAdapter.from(frame))
    }

    @Test fun trackedCameraPoseFeedsTheSamePacked3DGarmentPipeline() {
        val points = MutableList(33) { i -> BodyLandmark(i, 0.5f, 0.5f, 0f, 0.9f) }
        points[11] = BodyLandmark(11, 0.38f, 0.25f, -0.02f, 0.95f)
        points[12] = BodyLandmark(12, 0.62f, 0.25f, 0.02f, 0.95f)
        points[23] = BodyLandmark(23, 0.44f, 0.52f, -0.01f, 0.95f)
        points[24] = BodyLandmark(24, 0.56f, 0.52f, 0.01f, 0.95f)
        points[13] = BodyLandmark(13, 0.30f, 0.38f, -0.04f, 0.9f)
        points[15] = BodyLandmark(15, 0.24f, 0.50f, -0.05f, 0.9f)
        points[14] = BodyLandmark(14, 0.70f, 0.38f, 0.04f, 0.9f)
        points[16] = BodyLandmark(16, 0.76f, 0.50f, 0.05f, 0.9f)
        points[25] = BodyLandmark(25, 0.44f, 0.70f, -0.02f, 0.9f)
        points[27] = BodyLandmark(27, 0.43f, 0.88f, -0.03f, 0.9f)
        points[31] = BodyLandmark(31, 0.40f, 0.92f, -0.04f, 0.9f)
        points[26] = BodyLandmark(26, 0.56f, 0.70f, 0.02f, 0.9f)
        points[28] = BodyLandmark(28, 0.57f, 0.88f, 0.03f, 0.9f)
        points[32] = BodyLandmark(32, 0.60f, 0.92f, 0.04f, 0.9f)
        val frame = TrackedBodyFrame(3L, 640, 480, points, points, false)
        val rig = MediaPipeWorldRigAdapter.from(frame)!!
        val scene = Vipx3DSceneBuilder.build(rig)
        val cloth = Vipx3DClothRuntime().update(rig)
        val packed = Vipx3DGeometryPacker.pack(scene.garmentMeshes + cloth)
        assertNotNull("camera pose should produce a packed 3D garment mesh", packed)
        assertTrue(packed!!.vertices.size >= 18)
        assertTrue(packed.triangles.isNotEmpty())
        assertTrue(packed.triangles.all { it in 0 until packed.vertices.size / 3 })
    }


    @Test fun aspectCorrectionKeepsPortraitAndLandscapeJointsOnTheSameScreenCoordinates() {
        fun frame(width: Int, height: Int): TrackedBodyFrame {
            val points = MutableList(33) { i -> BodyLandmark(i, 0.5f, 0.5f, 0f, 0.95f) }
            points[11] = BodyLandmark(11, 0.38f, 0.25f, -0.02f, 0.95f)
            points[12] = BodyLandmark(12, 0.62f, 0.25f, 0.02f, 0.95f)
            points[23] = BodyLandmark(23, 0.44f, 0.70f, -0.01f, 0.95f)
            points[24] = BodyLandmark(24, 0.56f, 0.70f, 0.01f, 0.95f)
            points[13] = BodyLandmark(13, 0.30f, 0.38f, -0.04f, 0.9f)
            points[15] = BodyLandmark(15, 0.24f, 0.50f, -0.05f, 0.9f)
            points[14] = BodyLandmark(14, 0.70f, 0.38f, 0.04f, 0.9f)
            points[16] = BodyLandmark(16, 0.76f, 0.50f, 0.05f, 0.9f)
            points[25] = BodyLandmark(25, 0.44f, 0.78f, -0.02f, 0.9f)
            points[27] = BodyLandmark(27, 0.43f, 0.88f, -0.03f, 0.9f)
            points[31] = BodyLandmark(31, 0.40f, 0.92f, -0.04f, 0.9f)
            points[26] = BodyLandmark(26, 0.56f, 0.78f, 0.02f, 0.9f)
            points[28] = BodyLandmark(28, 0.57f, 0.88f, 0.03f, 0.9f)
            points[32] = BodyLandmark(32, 0.60f, 0.92f, 0.04f, 0.9f)
            return TrackedBodyFrame(4L, width, height, points, points, false)
        }

        val landscape = MediaPipeWorldRigAdapter.from(frame(640, 480))!!
        val portrait = MediaPipeWorldRigAdapter.from(frame(480, 960))!!
        val landscapeShoulder = landscape.joints.getValue("leftShoulder").position
        val portraitShoulder = portrait.joints.getValue("leftShoulder").position

        // After the renderer divides by its matching half-width/half-height,
        // both frames map back to the same normalized screen coordinate.
        assertEquals(-0.24, landscapeShoulder.x / (640.0 / 480.0), 1e-5)
        assertEquals(-0.24, portraitShoulder.x, 1e-5)
        assertEquals(0.5, landscapeShoulder.y, 1e-5)
        assertEquals(0.5, portraitShoulder.y / 2.0, 1e-5)
    }

}
