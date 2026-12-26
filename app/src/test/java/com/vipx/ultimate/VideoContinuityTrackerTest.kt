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
    fun elapsedTimeCannotPassWhenTheLastRenderedFrameIsStale() {
        val tracker = VideoContinuityTracker()
        for (time in 1_000L..61_000L step 1_000L) {
            tracker.update(time, (time / 1_000L).toInt(), true, true)
        }

        assertEquals(60L, tracker.elapsedSeconds(61_000L))
        // A frozen renderer just after the nominal 60-second mark must not pass.
        assertEquals(0L, tracker.elapsedSeconds(62_501L))
        assertEquals(0, tracker.update(62_501L, 61, true, true))
    }

    @Test
    fun rendererCounterRollbackStartsANewContinuityWindow() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000L, 100, true, true))
        assertEquals(1, tracker.update(2_000L, 130, true, true))

        // Simulate ExoPlayer/codec counter reset while output continues.
        assertEquals(0, tracker.update(2_100L, 1, true, true))
        assertEquals(0L, tracker.elapsedSeconds(2_100L))
        assertEquals(1, tracker.update(3_100L, 31, true, true))
        assertEquals(1L, tracker.elapsedSeconds(3_100L))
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
