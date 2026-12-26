package com.vipx.ultimate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePlaybackPolicyTest {
    @Test
    fun hiddenMutedStreamIsPaused() {
        assertFalse(
            shouldKeepLiveStreamPlaying(
                hasVisiblePlayerView = false,
                isSelectedAudioStream = false,
                hasAudioFocus = false
            )
        )
    }

    @Test
    fun visiblePreviewKeepsVideoRunningWithoutAudioFocus() {
        assertTrue(
            shouldKeepLiveStreamPlaying(
                hasVisiblePlayerView = true,
                isSelectedAudioStream = false,
                hasAudioFocus = false
            )
        )
    }

    @Test
    fun selectedAudioStreamRunsWithoutVisibleSurfaceWhenItOwnsFocus() {
        assertTrue(
            shouldKeepLiveStreamPlaying(
                hasVisiblePlayerView = false,
                isSelectedAudioStream = true,
                hasAudioFocus = true
            )
        )
    }

    @Test
    fun selectedStreamWithoutAudioFocusOrVisibleSurfaceIsPaused() {
        assertFalse(
            shouldKeepLiveStreamPlaying(
                hasVisiblePlayerView = false,
                isSelectedAudioStream = true,
                hasAudioFocus = false
            )
        )
    }
}
