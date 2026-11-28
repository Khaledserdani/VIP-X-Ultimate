package com.vipx.ultimate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseMotionSmoothingTest {
    private fun pose(offset: Float) = (0 until 33).map { index ->
        BodyLandmark(index, 0.2f + offset, 0.3f + offset, 0f, 0.95f)
    }

    @Test fun stationaryPoseKeepsJitterDamping() {
        assertEquals(0.68f, PoseMotionSmoothing.alpha(pose(0f), pose(0.001f)), 0.0001f)
    }

    @Test fun rapidJumpOrFallUsesLowLagResponse() {
        assertTrue(PoseMotionSmoothing.alpha(pose(0.12f), pose(0f)) >= 0.94f)
    }

    @Test fun moderateMovementUsesIntermediateResponse() {
        assertEquals(0.86f, PoseMotionSmoothing.alpha(pose(0.05f), pose(0f)), 0.0001f)
    }

    @Test fun missingHistoryDoesNotInventOrDelayPose() {
        assertEquals(1f, PoseMotionSmoothing.alpha(pose(0f), null), 0.0001f)
    }
}
