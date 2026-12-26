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

    fun update(
        nowMs: Long,
        renderedFrameCount: Int,
        isPlaying: Boolean,
        hasVisibleOutput: Boolean
    ): Int {
        if (!isPlaying || !hasVisibleOutput) {
            reset(renderedFrameCount)
            return 0
        }

        val lastFrameAt = lastRenderedFrameAtMs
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
        return (((nowMs - startedAt) * 100L) / requiredDurationMs)
            .coerceIn(0L, 100L).toInt()
    }

    /** Whole elapsed seconds in the current uninterrupted rendered-output window. */
    fun elapsedSeconds(nowMs: Long): Long {
        val startedAt = continuityStartedAtMs ?: return 0L
        return ((nowMs - startedAt) / 1_000L).coerceIn(0L, requiredDurationMs / 1_000L)
    }

    private fun reset(renderedFrameCount: Int) {
        previousRenderedFrameCount = renderedFrameCount
        lastRenderedFrameAtMs = null
        continuityStartedAtMs = null
    }
}
