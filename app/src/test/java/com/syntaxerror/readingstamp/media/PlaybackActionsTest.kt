package com.syntaxerror.readingstamp.media

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 재생 단추를 눌렀을 때 재생기에 시킬 일. 끝까지 들은 뒤에는 처음부터, 오류 뒤에는 다시 준비해서 재생하고,
 * 다른 파일이면 새로 준비한다. 상태 값은 Media3 `Player.STATE_*` 그대로다.
 */
class PlaybackActionsTest {

    @Test
    fun `끝난 뒤 누르면 처음으로 가서 재생한다`() {
        assertEquals(
            PlayTapAction.SEEK_START_AND_PLAY,
            PlaybackActions.forPlayTap(Player.STATE_ENDED, hasError = false, sameItem = true)
        )
    }

    @Test
    fun `오류 뒤 누르면 다시 준비한다`() {
        assertEquals(
            PlayTapAction.PREPARE_AND_PLAY,
            PlaybackActions.forPlayTap(Player.STATE_IDLE, hasError = true, sameItem = true)
        )
    }

    @Test
    fun `다른 파일이면 새로 준비한다`() {
        // 재생기가 어떤 상태든, 오류가 남아 있든 아니든 다른 파일은 새로 넣어 준비한다.
        for (state in ALL_STATES) {
            for (hasError in listOf(false, true)) {
                assertEquals(
                    "state=$state hasError=$hasError",
                    PlayTapAction.PREPARE_AND_PLAY,
                    PlaybackActions.forPlayTap(state, hasError, sameItem = false)
                )
            }
        }
    }

    @Test
    fun `준비된 같은 파일은 그냥 재생한다`() {
        // 일시정지한 곳에서 이어 간다. 아직 채우는 중(BUFFERING)이어도 준비는 이미 끝났다.
        assertEquals(
            PlayTapAction.PLAY,
            PlaybackActions.forPlayTap(Player.STATE_READY, hasError = false, sameItem = true)
        )
        assertEquals(
            PlayTapAction.PLAY,
            PlaybackActions.forPlayTap(Player.STATE_BUFFERING, hasError = false, sameItem = true)
        )
    }

    @Test
    fun `준비 전인 같은 파일은 준비부터 한다`() {
        // 오류 없이 IDLE이면 재생 원함만 켜서는 소리가 나지 않는다.
        assertEquals(
            PlayTapAction.PREPARE_AND_PLAY,
            PlaybackActions.forPlayTap(Player.STATE_IDLE, hasError = false, sameItem = true)
        )
    }

    private companion object {
        val ALL_STATES = listOf(Player.STATE_IDLE, Player.STATE_BUFFERING, Player.STATE_READY, Player.STATE_ENDED)
    }
}
