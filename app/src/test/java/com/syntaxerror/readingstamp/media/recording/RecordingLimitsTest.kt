package com.syntaxerror.readingstamp.media.recording

import org.junit.Assert.assertEquals
import org.junit.Test

/** 한 번에 최대 10분, 9분에 "1분 남았어요", 10분에 멈춤. 경계 값을 밀리초 단위로 본다. */
class RecordingLimitsTest {

    @Test
    fun `9분이 되기 전에는 신호가 없다`() {
        assertEquals(LimitSignal.NONE, RecordingLimits.signal(0))
        assertEquals(LimitSignal.NONE, RecordingLimits.signal(539_999))
    }

    @Test
    fun `9분이 되면 1분 남았다고 알린다`() {
        assertEquals(LimitSignal.ONE_MINUTE_LEFT, RecordingLimits.signal(540_000))
        assertEquals(LimitSignal.ONE_MINUTE_LEFT, RecordingLimits.signal(599_999))
    }

    @Test
    fun `10분이 되면 한도에 닿는다`() {
        assertEquals(LimitSignal.LIMIT_REACHED, RecordingLimits.signal(600_000))
        // 틱이 늦어 10분을 넘겨 불려도 한도에 닿은 것으로 본다.
        assertEquals(LimitSignal.LIMIT_REACHED, RecordingLimits.signal(600_001))
        assertEquals(LimitSignal.LIMIT_REACHED, RecordingLimits.signal(Long.MAX_VALUE))
    }

    @Test
    fun `한도는 10분이고 경고는 그 1분 전이다`() {
        assertEquals(600_000L, RecordingLimits.MAX_MS)
        assertEquals(540_000L, RecordingLimits.WARN_AT_MS)
        assertEquals(60_000L, RecordingLimits.MAX_MS - RecordingLimits.WARN_AT_MS)
    }
}
