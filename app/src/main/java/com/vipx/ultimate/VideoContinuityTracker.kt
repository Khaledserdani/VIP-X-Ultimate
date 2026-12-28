package com.vipx.ultimate

/**
 * Tracks continuous periods in which the video decoder reports newly rendered
 * output buffers while the playback surface is visible and the player is running.
 *
 * This is a renderer-output acceptance signal, not a claim that a person inspected
 * the display or that every frame was visually correct.
 */
internal class VideoContinuityTracker(
    private val maxFrameGapMs: Long = 1_500L,
    private val requiredDurationMs: Long = 60_000L
) {
    private var previousRenderedFrameCount = -1
    private var lastRenderedFrameAtMs: Long? = null
    private var continuityStartedAtMs: Long? = null
    private var needsFreshBaseline = true

    fun update(
        nowMs: Long,
        renderedFrameCount: Int,
        isPlaying: Boolean,
        hasVisibleOutput: Boolean
    ): Int {
        if (!isPlaying || !hasVisibleOutput || renderedFrameCount < 0) {
            reset(renderedFrameCount)
            return 0
        }

        val lastFrameAt = lastRenderedFrameAtMs
        if (lastFrameAt != null && nowMs < lastFrameAt) {
            // The caller's clock must be monotonic (elapsedRealtime on Android).
            // A rollback invalidates the previous continuity window.
            reset(renderedFrameCount)
            return 0
        }

        if (needsFreshBaseline || previousRenderedFrameCount < 0 ||
            renderedFrameCount < previousRenderedFrameCount) {
            // Establish a baseline for this observation epoch. The cumulative decoder
            // counter may include frames rendered before this surface became visible;
            // never treat that historical count as a fresh frame on the current surface.
            previousRenderedFrameCount = renderedFrameCount
            lastRenderedFrameAtMs = null
            continuityStartedAtMs = null
            needsFreshBaseline = false
            return 0
        }

        if (renderedFrameCount > previousRenderedFrameCount && renderedFrameCount > 0) {
            if (lastFrameAt == null || nowMs - lastFrameAt > maxFrameGapMs) {
                continuityStartedAtMs = nowMs
            }
            lastRenderedFrameAtMs = nowMs
            previousRenderedFrameCount = renderedFrameCount
        } else if (lastFrameAt == null || nowMs - lastFrameAt > maxFrameGapMs) {
            continuityStartedAtMs = null
            lastRenderedFrameAtMs = null
            previousRenderedFrameCount = renderedFrameCount
        }

        val startedAt = continuityStartedAtMs ?: return 0
        if (!hasFreshOutput(nowMs)) return 0
        return (((nowMs - startedAt) * 100L) / requiredDurationMs)
            .coerceIn(0L, 100L).toInt()
    }

    /** Whole elapsed seconds, but only while the most recent rendered frame is fresh. */
    fun elapsedSeconds(nowMs: Long): Long {
        val startedAt = continuityStartedAtMs ?: return 0L
        if (!hasFreshOutput(nowMs) || nowMs < startedAt) return 0L
        return ((nowMs - startedAt) / 1_000L).coerceIn(0L, requiredDurationMs / 1_000L)
    }

    private fun hasFreshOutput(nowMs: Long): Boolean {
        val lastFrameAt = lastRenderedFrameAtMs ?: return false
        return nowMs >= lastFrameAt && nowMs - lastFrameAt <= maxFrameGapMs
    }

    private fun reset(renderedFrameCount: Int) {
        previousRenderedFrameCount = renderedFrameCount
        lastRenderedFrameAtMs = null
        continuityStartedAtMs = null
        needsFreshBaseline = true
    }
}
