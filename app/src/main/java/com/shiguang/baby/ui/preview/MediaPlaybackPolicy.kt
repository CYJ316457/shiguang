package com.shiguang.baby.ui.preview

import androidx.media3.common.Player
import kotlin.math.abs

internal object MediaPlaybackPolicy {

    fun shouldRestart(playbackState: Int): Boolean = playbackState == Player.STATE_ENDED

    fun shouldPauseOnToggle(playbackState: Int, playWhenReady: Boolean): Boolean {
        return playWhenReady && playbackState != Player.STATE_ENDED
    }

    fun shouldShowPauseIcon(
        playbackState: Int,
        playWhenReady: Boolean,
        playbackSuppressionReason: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE
    ): Boolean {
        return playWhenReady &&
            playbackState != Player.STATE_IDLE &&
            playbackState != Player.STATE_ENDED &&
            playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
    }

    fun verticalPageDelta(totalX: Float, totalY: Float): Int {
        if (abs(totalY) <= 90f || abs(totalY) <= abs(totalX) * 1.15f) return 0
        return if (totalY < 0f) 1 else -1
    }

    /** 位移在触摸 slop 内且未多指，视为轻触 */
    fun isTap(totalX: Float, totalY: Float, slop: Float, multiTouch: Boolean = false): Boolean {
        return !multiTouch && slop > 0f && abs(totalX) <= slop && abs(totalY) <= slop
    }
}
