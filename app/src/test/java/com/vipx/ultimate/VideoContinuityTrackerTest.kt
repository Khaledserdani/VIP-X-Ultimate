package com.vipx.ultimate

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoContinuityTrackerTest {
    @Test
    fun reachesOneHundredOnlyAfterSixtyContinuousSecondsOfRenderedOutput() {
        val tracker = VideoContinuityTracker()
        var renderedFrames = 0
        var progress = 0

        // Sample every 500 ms, matching the UI poll interval. The first rendered
        // output starts the clock; a full 60 seconds must elapse before 100%.
        for (elapsedMs in 0L..60_000L step 500L) {
            renderedFrames += 15
            progress = tracker.update(
                nowMs = 10_000L + elapsedMs,
                renderedFrameCount = renderedFrames,
                isPlaying = true,
                hasVisibleOutput = true
            )
            assertEquals(
                "elapsed seconds at $elapsedMs ms",
                elapsedMs / 1_000L,
                tracker.elapsedSeconds(10_000L + elapsedMs)
            )
            if (elapsedMs < 60_000L) {
                assertEquals(
                    "must not pass before 60 seconds at $elapsedMs ms",
                    elapsedMs * 100 / 60_000,
                    progress.toLong()
                )
            }
        }

        assertEquals(100, progress)
        assertEquals(60L, tracker.elapsedSeconds(70_000L))
    }

    @Test
    fun resetsAfterRenderedOutputGapLongerThanOnePointFiveSeconds() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000, 1, true, true))
        assertEquals(1, tracker.update(2_000, 2, true, true))
        // A long gap restarts the continuity window at this newly rendered frame.
        assertEquals(0, tracker.update(4_000, 3, true, true))
        assertEquals(1, tracker.update(5_000, 4, true, true))
    }

    @Test
    fun resetsWhenPlaybackStopsOrPreviewSurfaceIsHidden() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000, 1, true, true))
        assertEquals(1, tracker.update(2_000, 2, true, true))
        assertEquals(0, tracker.update(2_500, 3, false, true))
        assertEquals(0, tracker.update(3_000, 4, true, false))
        assertEquals(0, tracker.update(4_000, 5, true, true))
    }

    @Test
    fun resetsWhenRenderedFrameCountStopsIncreasingForTooLong() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000, 1, true, true))
        assertEquals(1, tracker.update(2_000, 2, true, true))
        assertEquals(0, tracker.update(3_501, 2, true, true))
        assertEquals(0, tracker.update(4_001, 3, true, true))
    }
}
