package com.shiguang.baby.ui.preview

import androidx.media3.common.Player
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaPlaybackPolicyTest {

    @Test
    fun endedPlayback_requiresRestartAndShowsPlayIcon() {
        assertTrue(MediaPlaybackPolicy.shouldRestart(Player.STATE_ENDED))
        assertFalse(
            MediaPlaybackPolicy.shouldShowPauseIcon(
                playbackState = Player.STATE_ENDED,
                playWhenReady = true
            )
        )
    }

    @Test
    fun activePlaybackRequest_showsPauseIcon() {
        assertTrue(
            MediaPlaybackPolicy.shouldShowPauseIcon(
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE
            )
        )
        assertFalse(
            MediaPlaybackPolicy.shouldShowPauseIcon(
                playbackState = Player.STATE_READY,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE
            )
        )
    }

    @Test
    fun suppressedPlayback_showsPlayIcon() {
        assertFalse(
            MediaPlaybackPolicy.shouldShowPauseIcon(
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
            )
        )
    }

    @Test
    fun bufferingPlaybackRequest_canBePausedFromCustomButton() {
        assertTrue(
            MediaPlaybackPolicy.shouldPauseOnToggle(
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true
            )
        )
        assertFalse(
            MediaPlaybackPolicy.shouldPauseOnToggle(
                playbackState = Player.STATE_ENDED,
                playWhenReady = true
            )
        )
    }

    @Test
    fun verticalSwipeDirection_requiresDominantThresholdCrossing() {
        assertEquals(-1, MediaPlaybackPolicy.verticalPageDelta(totalX = 5f, totalY = 100f))
        assertEquals(1, MediaPlaybackPolicy.verticalPageDelta(totalX = 5f, totalY = -100f))
        assertEquals(0, MediaPlaybackPolicy.verticalPageDelta(totalX = 100f, totalY = -100f))
        assertEquals(0, MediaPlaybackPolicy.verticalPageDelta(totalX = 5f, totalY = -40f))
    }
}
