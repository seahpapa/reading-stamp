package com.syntaxerror.readingstamp.media.recording

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 녹음 서비스가 지금 조각의 녹음 시간을 재는 시계 시험. 일시정지한 동안(통화·다른 앱·아이가 멈춤)은 세지 않는다.
 * 화면에 보이는 시간 = 앞 조각들의 녹음 시간 + 이 시계.
 */
class SegmentClockTest {

    private var now = 50_000L
    private val clock = SegmentClock { now }

    @Test
    fun `시작하기 전에는 0이다`() {
        assertEquals(0L, clock.elapsedMs())
        now += 5_000L
        assertEquals(0L, clock.elapsedMs())
    }

    @Test
    fun `시작한 뒤 흐른 시간을 잰다`() {
        clock.start()
        now += 1_500L

        assertEquals(1_500L, clock.elapsedMs())
    }

    @Test
    fun `일시정지한 동안은 세지 않는다`() {
        clock.start()
        now += 1_000L
        clock.pause()
        now += 90_000L

        assertEquals(1_000L, clock.elapsedMs())

        clock.resume()
        now += 500L
        assertEquals(1_500L, clock.elapsedMs())

        // 두 번째 일시정지도 빼고, 같은 신호가 겹쳐 와도(멈춘 채 또 멈춤, 녹음 중에 또 이어서) 그대로다.
        clock.pause()
        clock.pause()
        now += 30_000L
        clock.resume()
        clock.resume()
        now += 250L
        assertEquals(1_750L, clock.elapsedMs())
    }

    @Test
    fun `처음으로 돌리면 지난 조각의 시간이 남지 않는다`() {
        clock.start()
        now += 4_000L
        clock.pause()

        clock.reset()
        now += 3_000L

        // 새 조각을 열기 전까지는 0이고, 이어서 하라는 신호도 시간을 늘리지 않는다.
        assertEquals(0L, clock.elapsedMs())
        clock.resume()
        now += 1_000L
        assertEquals(0L, clock.elapsedMs())
    }
}
