package com.vipx.ultimate

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoContinuityTrackerTest {
    @Test
    fun reachesOneHundredOnlyAfterSixtyContinuousSeconds() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000, 1, true, true))
        assertEquals(1, tracker.update(2_000, 30, true, true))
        assertEquals(50, tracker.update(31_000, 900, true, true))
        assertEquals(100, tracker.update(61_000, 1_800, true, true))
    }

    @Test
    fun resetsWhenRenderedFramesPauseForMoreThanOnePointFiveSeconds() {
        val tracker = VideoContinuityTracker()
        tracker.update(1_000, 1, true, true)
        assertEquals(0, tracker.update(3_000, 2, true, true))
        assertEquals(1, tracker.update(4_000, 30, true, true))
    }

    @Test
    fun resetsWhenPlaybackStopsOrPreviewSurfaceIsHidden() {
        val tracker = VideoContinuityTracker()
        tracker.update(1_000, 1, true, true)
        assertEquals(0, tracker.update(2_000, 30, false, true))
        assertEquals(0, tracker.update(3_000, 60, true, false))
        assertEquals(0, tracker.update(4_000, 90, true, true))
    }

    @Test
    fun doesNotAdvanceWhenRenderedFrameCountDoesNotIncrease() {
        val tracker = VideoContinuityTracker()
        tracker.update(1_000, 1, true, true)
        assertEquals(0, tracker.update(1_500, 1, true, true))
        assertEquals(0, tracker.update(2_600, 1, true, true))
    }
}
