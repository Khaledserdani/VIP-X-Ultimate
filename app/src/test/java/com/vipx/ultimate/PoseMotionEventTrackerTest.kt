package com.vipx.ultimate

import org.junit.Assert.assertEquals
import org.junit.Test

class PoseMotionEventTrackerTest {
    private fun rig(timestampMs: Long, pelvisY: Double, chestX: Double = 0.0): ArticulatedRig3D {
        fun joint(name: String, x: Double, y: Double) =
            RigJoint3D(name, Vec3(x, y, 0.0), 0.98, RigDataOrigin.MONOCULAR_ESTIMATE)
        val joints = listOf(
            joint("pelvis", 0.0, pelvisY),
            joint("chest", chestX, pelvisY + 0.60),
            joint("neck", chestX, pelvisY + 0.73),
            joint("leftShoulder", chestX - 0.24, pelvisY + 0.59),
            joint("rightShoulder", chestX + 0.24, pelvisY + 0.59),
            joint("leftHip", -0.14, pelvisY - 0.02),
            joint("rightHip", 0.14, pelvisY - 0.02),
            joint("leftElbow", -0.35, pelvisY + 0.35),
            joint("rightElbow", 0.35, pelvisY + 0.35),
            joint("leftWrist", -0.42, pelvisY + 0.18),
            joint("rightWrist", 0.42, pelvisY + 0.18),
            joint("leftKnee", -0.15, pelvisY - 0.35),
            joint("rightKnee", 0.15, pelvisY - 0.35),
            joint("leftAnkle", -0.16, pelvisY - 0.65),
            joint("rightAnkle", 0.16, pelvisY - 0.65)
        ).associateBy { it.name }
        return ArticulatedRig3D(joints, ArticulatedRig3D.humanBoneLayout, timestampMs * 1_000_000L)
    }

    @Test fun recognizesJumpAscentAirborneAndLandingAcrossFrames() {
        val tracker = PoseMotionEventTracker()
        assertEquals(BodyMotionEvent.STANDING, tracker.update(rig(100, -0.25)).event)
        assertEquals(BodyMotionEvent.JUMP_ASCENT, tracker.update(rig(200, -0.12)).event)
        assertEquals(BodyMotionEvent.AIRBORNE, tracker.update(rig(300, -0.10)).event)
        assertEquals(BodyMotionEvent.LANDING, tracker.update(rig(400, -0.23)).event)
    }

    @Test fun recognizesFallOnlyWithFastDownwardMotionAndStrongTorsoLean() {
        val tracker = PoseMotionEventTracker()
        tracker.update(rig(100, -0.25))
        assertEquals(BodyMotionEvent.FALLING, tracker.update(rig(200, -0.38, chestX = 0.55)).event)
    }
}
