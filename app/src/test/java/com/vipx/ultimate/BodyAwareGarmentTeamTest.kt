package com.vipx.ultimate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyAwareGarmentTeamTest {
    private fun rig(): ArticulatedRig3D {
        fun joint(name: String, x: Double, y: Double) =
            RigJoint3D(name, Vec3(x, y, 0.0), 0.95, RigDataOrigin.MONOCULAR_ESTIMATE)
        val joints = listOf(
            joint("pelvis", 0.0, -0.25), joint("chest", 0.0, 0.35), joint("neck", 0.0, 0.48),
            joint("leftShoulder", -0.24, 0.34), joint("rightShoulder", 0.24, 0.34),
            joint("leftElbow", -0.36, 0.12), joint("rightElbow", 0.36, 0.12),
            joint("leftWrist", -0.42, -0.04), joint("rightWrist", 0.42, -0.04),
            joint("leftHip", -0.14, -0.27), joint("rightHip", 0.14, -0.27),
            joint("leftKnee", -0.15, -0.60), joint("rightKnee", 0.15, -0.60),
            joint("leftAnkle", -0.16, -0.90), joint("rightAnkle", 0.16, -0.90)
        ).associateBy { it.name }
        return ArticulatedRig3D(joints, ArticulatedRig3D.humanBoneLayout, 100_000_000L)
    }

    private fun frame(): TrackedBodyFrame {
        val points = MutableList(33) { index -> BodyLandmark(index, 0.5f, 0.5f, 0f, 0.95f) }
        fun set(index: Int, x: Float, y: Float) { points[index] = points[index].copy(x = x, y = y) }
        set(11, 0.38f, 0.25f); set(12, 0.62f, 0.25f)
        set(13, 0.32f, 0.40f); set(14, 0.68f, 0.40f)
        set(15, 0.28f, 0.52f); set(16, 0.72f, 0.52f)
        set(23, 0.43f, 0.52f); set(24, 0.57f, 0.52f)
        set(25, 0.42f, 0.70f); set(26, 0.58f, 0.70f)
        set(27, 0.41f, 0.88f); set(28, 0.59f, 0.88f)
        return TrackedBodyFrame(100L, 640, 480, points, points, true)
    }

    @Test fun allFourSpecialistsUseTheObservedBodyAndMotion() {
        val reports = BodyAwareGarmentTeam.analyze(
            frame(), rig(), SheerGarmentStyle.LACE_OVERLAY,
            BodyMotionState(BodyMotionEvent.JUMP_ASCENT, 0.8, 12.0)
        )
        assertEquals(4, reports.size)
        assertTrue(reports[0].second.contains("عرض الكتفين"))
        assertTrue(reports[1].second.contains("LACE_OVERLAY"))
        assertTrue(reports[2].second.contains("قفز"))
        assertTrue(reports[3].second.contains("جودة التتبع"))
    }
}
