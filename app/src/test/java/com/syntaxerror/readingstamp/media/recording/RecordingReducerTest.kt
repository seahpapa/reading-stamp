package com.syntaxerror.readingstamp.media.recording

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 녹음 화면 상태 규칙 시험. 녹음 서비스가 보내는 일([RecordingEvent])을 화면 상태([RecordingUiState])로 바꾼다.
 * 시간은 서비스가 재서 [RecordingEvent.Tick]으로 보내고, 리듀서는 녹음 중일 때만 그 시간을 받는다.
 */
class RecordingReducerTest {

    private val idle = RecordingUiState()

    private fun reduce(state: RecordingUiState, vararg events: RecordingEvent): RecordingUiState =
        events.fold(state) { current, event -> RecordingReducer.reduce(current, event) }

    /** 새 기록 녹음을 막 시작한 상태. [baseMs]는 앞 조각들이 이미 녹음한 시간이다. */
    private fun recording(baseMs: Long = 0L): RecordingUiState =
        reduce(idle, RecordingEvent.Started("take-1", TakePurpose.NEW_SESSION, sessionId = null, baseMs = baseMs))

    @Test
    fun `시작하면 녹음 중이 되고 앞 조각들의 시간부터 센다`() {
        val failedBefore = reduce(idle, RecordingEvent.Failed("녹음이 너무 짧아요"))

        val state = reduce(
            failedBefore,
            RecordingEvent.Started("take-7", TakePurpose.RERECORD, sessionId = "session-3", baseMs = 125_000L)
        )

        assertEquals(RecordingPhase.RECORDING, state.phase)
        assertEquals("take-7", state.takeId)
        assertEquals(TakePurpose.RERECORD, state.purpose)
        assertEquals("session-3", state.sessionId)
        assertEquals(125_000L, state.elapsedMs)
        assertFalse(state.warning)
        assertFalse(state.limitReached)
        assertNull(state.interrupted)
        assertNull(state.previewFile)
        // 새로 시작하면 지난 실패 안내는 지운다.
        assertNull(state.error)
    }

    @Test
    fun `9분이 되면 1분 남았어요가 켜진다`() {
        val before = reduce(recording(), RecordingEvent.Tick(RecordingLimits.WARN_AT_MS - 1))
        assertFalse(before.warning)
        assertEquals(539_999L, before.elapsedMs)

        val state = reduce(before, RecordingEvent.Tick(RecordingLimits.WARN_AT_MS))

        assertTrue(state.warning)
        assertFalse(state.limitReached)
        assertEquals(RecordingPhase.RECORDING, state.phase)
        assertEquals(540_000L, state.elapsedMs)
    }

    @Test
    fun `10분이 되면 끝 표시가 켜진다`() {
        val before = reduce(recording(), RecordingEvent.Tick(RecordingLimits.MAX_MS - 1))
        assertFalse(before.limitReached)

        val state = reduce(before, RecordingEvent.Tick(RecordingLimits.MAX_MS))

        assertTrue(state.limitReached)
        assertTrue(state.warning)
        assertEquals(600_000L, state.elapsedMs)
    }

    @Test
    fun `앞 조각들이 이미 9분을 넘었으면 시작하자마자 1분 남았어요다`() {
        val state = recording(baseMs = 550_000L)

        assertTrue(state.warning)
        assertFalse(state.limitReached)
    }

    @Test
    fun `방해를 받으면 일시정지되고 이유가 남는다`() {
        val running = reduce(recording(), RecordingEvent.Tick(42_000L))

        val byCall = reduce(running, RecordingEvent.Interrupted(InterruptReason.FOCUS_LOSS))
        val byOtherApp = reduce(running, RecordingEvent.Interrupted(InterruptReason.MIC_TAKEN))

        assertEquals(RecordingPhase.PAUSED, byCall.phase)
        assertEquals(InterruptReason.FOCUS_LOSS, byCall.interrupted)
        assertEquals(42_000L, byCall.elapsedMs)
        assertEquals(RecordingPhase.PAUSED, byOtherApp.phase)
        assertEquals(InterruptReason.MIC_TAKEN, byOtherApp.interrupted)
    }

    @Test
    fun `스스로 일시정지하면 이유가 없다`() {
        val state = reduce(recording(), RecordingEvent.Tick(3_000L), RecordingEvent.Paused)

        assertEquals(RecordingPhase.PAUSED, state.phase)
        assertNull(state.interrupted)
        assertEquals(3_000L, state.elapsedMs)
    }

    @Test
    fun `녹음 중이 아닐 때 온 방해는 아무것도 바꾸지 않는다`() {
        // 아이가 스스로 멈춘 뒤에 전화가 와도 "전화 때문에 멈췄어요"가 되지 않는다.
        val paused = reduce(recording(), RecordingEvent.Paused)
        assertEquals(paused, reduce(paused, RecordingEvent.Interrupted(InterruptReason.FOCUS_LOSS)))
        assertEquals(idle, reduce(idle, RecordingEvent.Interrupted(InterruptReason.MIC_TAKEN)))
    }

    @Test
    fun `이어서 하려다 통화 때문에 막히면 일시정지인 채로 까닭을 보인다`() {
        // 아이가 스스로 멈춘 뒤 통화 중에 [이어서]를 눌렀다. 녹음은 이어지지 않고 "전화나 다른 앱 때문에" 안내가 뜬다.
        val paused = reduce(recording(), RecordingEvent.Tick(12_000L), RecordingEvent.Paused)

        val refused = reduce(paused, RecordingEvent.ResumeRefused(InterruptReason.FOCUS_LOSS))

        assertEquals(RecordingPhase.PAUSED, refused.phase)
        assertEquals(InterruptReason.FOCUS_LOSS, refused.interrupted)
        assertEquals(12_000L, refused.elapsedMs)
        // 녹음 중이거나 녹음이 없을 때 온 것은 아무것도 바꾸지 않는다.
        val running = recording()
        assertEquals(running, reduce(running, RecordingEvent.ResumeRefused(InterruptReason.FOCUS_LOSS)))
        assertEquals(idle, reduce(idle, RecordingEvent.ResumeRefused(InterruptReason.FOCUS_LOSS)))
        // 통화가 끝나 이어서 하면 안내가 사라진다.
        assertNull(reduce(refused, RecordingEvent.Resumed).interrupted)
    }

    @Test
    fun `일시정지 중에는 시간이 늘지 않는다`() {
        val interrupted = reduce(
            recording(),
            RecordingEvent.Tick(530_000L),
            RecordingEvent.Interrupted(InterruptReason.FOCUS_LOSS)
        )

        // 통화가 길어져도 시간·1분 남음·끝 표시가 그대로다.
        val afterCall = reduce(
            interrupted,
            RecordingEvent.Tick(545_000L),
            RecordingEvent.Tick(RecordingLimits.MAX_MS + 30_000L)
        )
        assertEquals(interrupted, afterCall)
        assertEquals(530_000L, afterCall.elapsedMs)
        assertFalse(afterCall.warning)
        assertFalse(afterCall.limitReached)

        // 스스로 멈춘 동안도 같다.
        val paused = reduce(recording(), RecordingEvent.Tick(7_000L), RecordingEvent.Paused)
        assertEquals(paused, reduce(paused, RecordingEvent.Tick(60_000L)))

        // 이어서 하면 다시 센다.
        val resumed = reduce(afterCall, RecordingEvent.Resumed, RecordingEvent.Tick(530_250L))
        assertEquals(530_250L, resumed.elapsedMs)
    }

    @Test
    fun `이어서 하면 이유가 지워진다`() {
        val interrupted = reduce(
            recording(),
            RecordingEvent.Tick(10_000L),
            RecordingEvent.Interrupted(InterruptReason.MIC_TAKEN)
        )

        val state = reduce(interrupted, RecordingEvent.Resumed)

        assertEquals(RecordingPhase.RECORDING, state.phase)
        assertNull(state.interrupted)
        assertEquals(10_000L, state.elapsedMs)
    }

    @Test
    fun `멈추면 미리 듣기 파일이 생긴다`() {
        val preview = File("takes/take-1/take.aac")
        val running = reduce(recording(), RecordingEvent.Tick(61_000L))

        val state = reduce(running, RecordingEvent.Stopped(preview))

        assertEquals(RecordingPhase.STOPPED, state.phase)
        assertEquals(preview, state.previewFile)
        // 무슨 녹음이었는지와 녹음한 시간은 저장할 때까지 남는다.
        assertEquals("take-1", state.takeId)
        assertEquals(TakePurpose.NEW_SESSION, state.purpose)
        assertEquals(61_000L, state.elapsedMs)
    }

    @Test
    fun `방해받아 멈춘 채로 끝내도 미리 듣기가 되고 이유는 지운다`() {
        val preview = File("takes/take-1/take.aac")
        val interrupted = reduce(recording(), RecordingEvent.Interrupted(InterruptReason.FOCUS_LOSS))

        val state = reduce(interrupted, RecordingEvent.Stopped(preview))

        assertEquals(RecordingPhase.STOPPED, state.phase)
        assertEquals(preview, state.previewFile)
        assertNull(state.interrupted)
    }

    @Test
    fun `10분에 멈추면 끝 표시가 남는다`() {
        val preview = File("takes/take-1/take.aac")

        val state = reduce(recording(), RecordingEvent.Tick(RecordingLimits.MAX_MS), RecordingEvent.Stopped(preview))

        assertEquals(RecordingPhase.STOPPED, state.phase)
        assertTrue(state.limitReached)
    }

    @Test
    fun `녹음 묶음 없이 온 멈춤은 무시한다`() {
        // 어떤 녹음인지 모르는 미리 듣기는 저장도 버리기도 할 수 없어 상태가 굳는다. 시작 없이 온 멈춤은 받지 않는다.
        val preview = File("takes/take-1/take.aac")
        val failed = reduce(idle, RecordingEvent.Failed("녹음을 시작하지 못했어요"))

        assertEquals(idle, reduce(idle, RecordingEvent.Stopped(preview)))
        assertEquals(failed, reduce(failed, RecordingEvent.Stopped(preview)))
    }

    @Test
    fun `멈춘 뒤에 늦게 온 시간은 반영하지 않는다`() {
        val stopped = reduce(
            recording(),
            RecordingEvent.Tick(5_000L),
            RecordingEvent.Stopped(File("takes/take-1/take.aac"))
        )

        assertEquals(stopped, reduce(stopped, RecordingEvent.Tick(5_250L)))
        assertEquals(idle, reduce(idle, RecordingEvent.Tick(5_250L)))
    }

    @Test
    fun `실패하면 처음 상태로 돌아가고 까닭이 남는다`() {
        val state = reduce(recording(), RecordingEvent.Tick(200L), RecordingEvent.Failed("녹음이 너무 짧아요"))

        assertEquals(RecordingUiState(error = "녹음이 너무 짧아요"), state)
    }

    @Test
    fun `지우면 처음 상태로 돌아간다`() {
        val stopped = reduce(
            recording(),
            RecordingEvent.Tick(9_000L),
            RecordingEvent.Stopped(File("takes/take-1/take.aac"))
        )
        val failed = reduce(idle, RecordingEvent.Failed("녹음을 시작하지 못했어요"))

        assertEquals(idle, reduce(stopped, RecordingEvent.Cleared))
        assertEquals(idle, reduce(failed, RecordingEvent.Cleared))
    }
}
