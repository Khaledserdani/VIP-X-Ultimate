package com.vipx.ultimate

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoContinuityTrackerTest {
    @Test
    fun reachesOneHundredOnlyAfterSixtySecondsOfNewlyObservedRenderedOutput() {
        val tracker = VideoContinuityTracker()
        var renderedFrames = 15

        // First sample is only a baseline: its cumulative count may include frames
        // rendered before this surface/observation epoch became visible.
        assertEquals(0, tracker.update(10_000L, renderedFrames, true, true))
        assertEquals(0L, tracker.elapsedSeconds(10_000L))

        var progress = 0
        for (elapsedMs in 500L..60_500L step 500L) {
            renderedFrames += 15
            progress = tracker.update(
                nowMs = 10_000L + elapsedMs,
                renderedFrameCount = renderedFrames,
                isPlaying = true,
                hasVisibleOutput = true
            )
            val expectedSeconds = (elapsedMs - 500L) / 1_000L
            assertEquals(
                "elapsed seconds at $elapsedMs ms",
                expectedSeconds,
                tracker.elapsedSeconds(10_000L + elapsedMs)
            )
            if (elapsedMs < 60_500L) {
                assertEquals(
                    "must not pass before 60 seconds at $elapsedMs ms",
                    (elapsedMs - 500L) * 100 / 60_000,
                    progress.toLong()
                )
            }
        }

        assertEquals(100, progress)
        assertEquals(60L, tracker.elapsedSeconds(70_500L))
    }

    @Test
    fun resetsAfterRenderedOutputGapLongerThanOnePointFiveSeconds() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000L, 1, true, true)) // baseline
        assertEquals(0, tracker.update(2_000L, 2, true, true)) // first fresh frame
        assertEquals(1, tracker.update(3_000L, 3, true, true))
        // A long gap restarts at the newly observed frame.
        assertEquals(0, tracker.update(5_000L, 4, true, true))
        assertEquals(1, tracker.update(6_000L, 5, true, true))
    }

    @Test
    fun resetsWhenPlaybackStopsOrPreviewSurfaceIsHidden() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000L, 1, true, true)) // baseline
        assertEquals(0, tracker.update(2_000L, 2, true, true))
        assertEquals(1, tracker.update(3_000L, 3, true, true))
        assertEquals(0, tracker.update(3_500L, 4, false, true))
        assertEquals(0, tracker.update(4_000L, 5, true, false))
        assertEquals(0, tracker.update(5_000L, 6, true, true)) // fresh baseline
        assertEquals(0, tracker.update(5_500L, 7, true, true)) // new start
    }

    @Test
    fun elapsedTimeCannotPassWhenTheLastRenderedFrameIsStale() {
        val tracker = VideoContinuityTracker()
        tracker.update(1_000L, 1, true, true) // baseline
        for (time in 2_000L..62_000L step 1_000L) {
            tracker.update(time, (time / 1_000L).toInt(), true, true)
        }

        assertEquals(60L, tracker.elapsedSeconds(62_000L))
        assertEquals(0L, tracker.elapsedSeconds(63_501L))
        assertEquals(0, tracker.update(63_501L, 62, true, true))
    }

    @Test
    fun rendererCounterRollbackStartsWithANewBaseline() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000L, 100, true, true)) // baseline
        assertEquals(0, tracker.update(2_000L, 130, true, true)) // first frame
        assertEquals(1, tracker.update(3_000L, 160, true, true))

        assertEquals(0, tracker.update(3_100L, 1, true, true))
        assertEquals(0L, tracker.elapsedSeconds(3_100L))
        assertEquals(0, tracker.update(4_100L, 31, true, true))
        assertEquals(1, tracker.update(5_100L, 61, true, true))
    }

    @Test
    fun resetsWhenRenderedFrameCountStopsIncreasingForTooLong() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000L, 1, true, true)) // baseline
        assertEquals(0, tracker.update(2_000L, 2, true, true))
        assertEquals(1, tracker.update(3_000L, 3, true, true))
        assertEquals(0, tracker.update(4_501L, 3, true, true))
        assertEquals(0, tracker.update(5_001L, 4, true, true))
    }
}
