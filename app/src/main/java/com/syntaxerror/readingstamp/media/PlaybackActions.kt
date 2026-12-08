package com.syntaxerror.readingstamp.media

import androidx.media3.common.Player

/** 재생 단추를 눌렀을 때 재생기에 시킬 일. 어느 것이든 마지막에는 재생한다. */
enum class PlayTapAction {
    /** 파일을 넣고 준비한 뒤 재생한다. 다른 파일이거나, 오류 뒤이거나, 아직 준비 전일 때. */
    PREPARE_AND_PLAY,

    /** 처음으로 돌아가 재생한다. 끝까지 들은 뒤일 때. */
    SEEK_START_AND_PLAY,

    /** 멈춘 곳에서 이어 재생한다. */
    PLAY
}

/**
 * 재생 단추를 누르면 무엇을 할지 정한다. 재생기를 건드리지 않는 순수 함수라 JVM 시험으로 본다.
 *
 * Media3 `Util.handlePlayButtonAction`과 같은 규칙이다. 끝난(ENDED) 재생기는 처음으로 돌아가지 않으면 다시 소리를 내지
 * 않고, 오류로 멈춘(IDLE) 재생기는 다시 준비하지 않으면 다시 시도하지 않는다.
 */
object PlaybackActions {

    /**
     * @param playbackState 재생기의 지금 상태(`Player.STATE_*`).
     * @param hasError 재생기에 오류가 남아 있는가(`Player.playerError != null`).
     * @param sameItem 누른 파일이 재생기에 들어 있는 파일인가.
     */
    fun forPlayTap(playbackState: Int, hasError: Boolean, sameItem: Boolean): PlayTapAction = when {
        !sameItem || hasError || playbackState == Player.STATE_IDLE -> PlayTapAction.PREPARE_AND_PLAY
        playbackState == Player.STATE_ENDED -> PlayTapAction.SEEK_START_AND_PLAY
        else -> PlayTapAction.PLAY
    }
}
