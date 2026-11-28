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
        return TrackedBodyFrame(100L, 1000, 1000, points, emptyList(), false)
    }

    @Test fun createsOverlayAnchoredToBodyLandmarks() {
        val original = frame()
        val before = original.imageLandmarks.toList()
        val mesh = PoseGarmentRig.build(original)
        assertTrue(mesh.valid)
        assertEquals(13, mesh.vertices.size)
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
        assertEquals(13, mesh.vertices.size)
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
