package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class PoseGarmentRigTest {
    private fun frame(): TrackedBodyFrame {
        val points = MutableList(33) { index ->
            BodyLandmark(index, 0.5f, 0.5f, 0f, 0.95f)
        }
        points[11] = BodyLandmark(11, 0.40f, 0.20f, 0f, 0.99f)
        points[12] = BodyLandmark(12, 0.60f, 0.20f, 0f, 0.99f)
        points[13] = BodyLandmark(13, 0.32f, 0.34f, 0f, 0.95f)
        points[14] = BodyLandmark(14, 0.68f, 0.34f, 0f, 0.95f)
        points[15] = BodyLandmark(15, 0.28f, 0.48f, 0f, 0.95f)
        points[16] = BodyLandmark(16, 0.72f, 0.48f, 0f, 0.95f)
        points[23] = BodyLandmark(23, 0.43f, 0.62f, 0f, 0.99f)
        points[24] = BodyLandmark(24, 0.57f, 0.62f, 0f, 0.99f)
        points[25] = BodyLandmark(25, 0.40f, 0.79f, 0f, 0.95f)
        points[26] = BodyLandmark(26, 0.60f, 0.79f, 0f, 0.95f)
        points[27] = BodyLandmark(27, 0.39f, 0.94f, 0f, 0.95f)
        points[28] = BodyLandmark(28, 0.61f, 0.94f, 0f, 0.95f)
        points[31] = BodyLandmark(31, 0.36f, 0.96f, 0f, 0.92f)
        points[32] = BodyLandmark(32, 0.64f, 0.96f, 0f, 0.92f)
        return TrackedBodyFrame(100L, 1000, 1000, points, emptyList(), false)
    }

    @Test fun createsOverlayAnchoredToBodyLandmarks() {
        val original = frame()
        val before = original.imageLandmarks.toList()
        val mesh = PoseGarmentRig.build(original)
        assertTrue(mesh.valid)
        assertEquals(17, mesh.vertices.size)
        assertEquals(2, mesh.legContours.size)
        assertTrue(mesh.legContours.all { it.size == 6 })
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 8, 9), mesh.bodyAnchorIndices)
        assertEquals(before, original.imageLandmarks)
    }


    @Test fun usesDenseSegmentationContourWhenAvailable() {
        val width = 100
        val height = 100
        val mask = FloatArray(width * height)
        for (y in 10 until 90) {
            val halfWidth = when {
                y < 30 -> 12
                y < 62 -> 20
                else -> 16
            }
            for (x in (50 - halfWidth)..(50 + halfWidth)) {
                mask[y * width + x] = 0.95f
            }
        }
        val silhouette = PersonSilhouette.fromConfidenceMask(width, height, mask)
        assertNotNull(silhouette)
        assertTrue(silhouette!!.rowLeftEdges.size >= 24)
        assertEquals(silhouette.rowLeftEdges.size, silhouette.rowRightEdges.size)

        val mesh = PoseGarmentRig.build(frame().copy(silhouette = silhouette))
        assertTrue(mesh.valid)
        assertTrue("dense contour should be attached", mesh.torsoContour.size >= 24)
        assertTrue(mesh.torsoContour.all { it.x in 0f..1f && it.y in 0f..1f })
    }


    @Test fun followsTiltedAndRotatedPelvisAnchors() {
        val original = frame()
        val points = original.imageLandmarks.toMutableList()
        // The pelvis is turned/tilted: the right hip is lower and shifted
        // rather than lying on an invented horizontal hip line.
        points[23] = points[23].copy(x = 0.44f, y = 0.61f)
        points[24] = points[24].copy(x = 0.58f, y = 0.68f)
        val mesh = PoseGarmentRig.build(original.copy(imageLandmarks = points))
        assertTrue(mesh.valid)
        assertEquals(points[23].x, mesh.vertices[8].x, 0.0001f)
        assertEquals(points[23].y, mesh.vertices[8].y, 0.0001f)
        assertEquals(points[24].x, mesh.vertices[9].x, 0.0001f)
        assertEquals(points[24].y, mesh.vertices[9].y, 0.0001f)
        // Chest anchors move with torso lean, rather than staying vertical.
        assertTrue(mesh.vertices[11].x < mesh.vertices[12].x)
        assertTrue(mesh.vertices[11].y < mesh.vertices[8].y)
    }

    @Test fun waistAndChestFollowIndependentTorsoSides() {
        val original = frame()
        val points = original.imageLandmarks.toMutableList()
        points[11] = points[11].copy(x = 0.38f, y = 0.18f)
        points[12] = points[12].copy(x = 0.62f, y = 0.22f)
        points[23] = points[23].copy(x = 0.43f, y = 0.64f)
        points[24] = points[24].copy(x = 0.60f, y = 0.72f)
        val mesh = PoseGarmentRig.build(original.copy(imageLandmarks = points))
        assertTrue(mesh.valid)
        // Waist (6,7) and chest (11,12) must inherit the slanted side lines.
        assertTrue(kotlin.math.abs(mesh.vertices[6].y - mesh.vertices[7].y) > 0.01f)
        assertTrue(kotlin.math.abs(mesh.vertices[11].y - mesh.vertices[12].y) > 0.005f)
        assertEquals(17, mesh.vertices.size)
    }

    @Test fun chestAbdomenAndSeatAnchorsFollowTorsoBendIndependently() {
        val original = frame()
        val points = original.imageLandmarks.toMutableList()
        points[11] = points[11].copy(x = 0.34f, y = 0.18f)
        points[12] = points[12].copy(x = 0.63f, y = 0.24f)
        points[23] = points[23].copy(x = 0.41f, y = 0.67f)
        points[24] = points[24].copy(x = 0.66f, y = 0.75f)
        val mesh = PoseGarmentRig.build(original.copy(imageLandmarks = points))
        assertTrue(mesh.valid)
        assertEquals(17, mesh.vertices.size)
        // Chest (11,12), abdomen (13,14) and seat (15,16) each
        // remain attached to their own left/right torso side.
        for ((leftIndex, rightIndex) in listOf(11 to 12, 13 to 14, 15 to 16)) {
            assertTrue(mesh.vertices[leftIndex].x < mesh.vertices[rightIndex].x)
            assertTrue(mesh.vertices[leftIndex].y.isFinite())
            assertTrue(mesh.vertices[rightIndex].y.isFinite())
        }
        assertTrue("abdomen must lie between chest and pelvis",
            mesh.vertices[13].y < mesh.vertices[15].y)
    }

    @Test fun keepsTorsoVisibleInNearProfileTurnWhenMaskIsAvailable() {
        val original = frame()
        val points = original.imageLandmarks.toMutableList()
        // Near-profile projection: left/right shoulder and hip X values almost overlap.
        points[11] = points[11].copy(x = 0.496f, y = 0.20f)
        points[12] = points[12].copy(x = 0.504f, y = 0.21f)
        points[23] = points[23].copy(x = 0.497f, y = 0.62f)
        points[24] = points[24].copy(x = 0.505f, y = 0.63f)
        val width = 100
        val height = 100
        val mask = FloatArray(width * height)
        for (y in 10 until 90) for (x in 43..57) mask[y * width + x] = 0.95f
        val silhouette = PersonSilhouette.fromConfidenceMask(width, height, mask)
        assertNotNull(silhouette)
        val mesh = PoseGarmentRig.build(original.copy(imageLandmarks = points, silhouette = silhouette))
        assertTrue("side-on torso should remain trackable with a valid mask", mesh.valid)
        assertTrue("mask contour should supply the visible width", mesh.torsoContour.size >= 24)
    }

    @Test fun tracksFullBodyWhenJumpingOrFallingHorizontally() {
        val original = frame()
        val points = original.imageLandmarks.toMutableList()
        // Body is rotated almost horizontal in the frame, as in a sideways fall.
        points[11] = points[11].copy(x = 0.20f, y = 0.43f)
        points[12] = points[12].copy(x = 0.20f, y = 0.57f)
        points[23] = points[23].copy(x = 0.78f, y = 0.43f)
        points[24] = points[24].copy(x = 0.78f, y = 0.57f)
        points[25] = points[25].copy(x = 0.90f, y = 0.35f)
        points[26] = points[26].copy(x = 0.90f, y = 0.65f)
        points[27] = points[27].copy(x = 0.98f, y = 0.30f)
        points[28] = points[28].copy(x = 0.98f, y = 0.70f)
        points[31] = points[31].copy(x = 1.00f, y = 0.27f)
        points[32] = points[32].copy(x = 1.00f, y = 0.73f)
        val mesh = PoseGarmentRig.build(original.copy(imageLandmarks = points))
        assertTrue("horizontal fall must not be rejected by screen-Y ordering", mesh.valid)
        assertEquals("both leg panels should remain represented", 2, mesh.legContours.size)
    }

    @Test fun keepsDenseTorsoContourWhenBodyIsUpsideDown() {
        val original = frame()
        val inverted = original.imageLandmarks.map { it.copy(y = 1f - it.y) }
        val width = 100
        val height = 100
        val mask = FloatArray(width * height)
        for (y in 10 until 90) {
            val halfWidth = if (y in 30..62) 20 else 14
            for (x in (50 - halfWidth)..(50 + halfWidth)) mask[y * width + x] = .95f
        }
        val silhouette = PersonSilhouette.fromConfidenceMask(width, height, mask)
        assertNotNull(silhouette)
        val mesh = PoseGarmentRig.build(
            original.copy(imageLandmarks = inverted, silhouette = silhouette)
        )
        assertTrue(mesh.valid)
        assertTrue("inverted torso should retain dense visible boundaries", mesh.torsoContour.size >= 24)
    }

    @Test fun drawsFarLegBeforeNearLegUsingWorldDepth() {
        val original = frame()
        val world = original.imageLandmarks.mapIndexed { index, point ->
            when (index) {
                23 -> point.copy(z = -0.20f) // left leg nearer camera
                24 -> point.copy(z = 0.20f)  // right leg farther away
                else -> point
            }
        }
        val mesh = PoseGarmentRig.build(original.copy(worldLandmarks = world))
        assertTrue(mesh.valid)
        assertEquals(2, mesh.legContours.size)
        assertTrue("far/right leg should be painted first", mesh.legContours[0][0].x > 0.5f)
    }

    @Test fun tracksInvertedPoseWithoutAssumingHeadIsAbovePelvis() {
        val original = frame()
        val points = original.imageLandmarks.map { it.copy(y = 1f - it.y) }
        val mesh = PoseGarmentRig.build(original.copy(imageLandmarks = points))
        assertTrue("inverted pose should remain valid when landmarks are reliable", mesh.valid)
        assertEquals(2, mesh.legContours.size)
    }

    @Test fun rejectsLowConfidenceBodyAnchors() {
        val original = frame()
        val points = original.imageLandmarks.toMutableList()
        points[11] = points[11].copy(confidence = 0.1f)
        val weak = original.copy(imageLandmarks = points)
        assertFalse(PoseGarmentRig.build(weak).valid)
    }

    @Test fun rejectsInvalidNormalizedCoordinates() {
        val original = frame()
        val points = original.imageLandmarks.toMutableList()
        points[12] = points[12].copy(x = 1.4f)
        assertFalse(PoseGarmentRig.build(original.copy(imageLandmarks = points)).valid)
    }
}
