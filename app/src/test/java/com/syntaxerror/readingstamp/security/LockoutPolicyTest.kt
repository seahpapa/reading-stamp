package com.syntaxerror.readingstamp.security

import org.junit.Assert.assertEquals
import org.junit.Test

/** 틀린 횟수에 따른 잠금 대기와, 기기 시계를 만져도 풀리지 않는지 보는 시험. */
class LockoutPolicyTest {

    private val lastWall = 1_700_000_000_000L
    private val lastElapsed = 5_000_000L

    private fun remaining(failCount: Int, nowWall: Long, nowElapsed: Long): Long =
        LockoutPolicy.remainingMs(
            failCount = failCount,
            lastFailWall = lastWall,
            lastFailElapsed = lastElapsed,
            nowWall = nowWall,
            nowElapsed = nowElapsed
        )

    @Test
    fun `4번까지는 기다리지 않는다`() {
        for (fails in 0..4) {
            assertEquals("실패 ${fails}번", 0L, LockoutPolicy.waitMs(fails))
        }
        // 기다릴 일이 없으면 시각이 어떻든 남은 시간은 0이다.
        assertEquals(0L, remaining(4, nowWall = lastWall, nowElapsed = lastElapsed))
        assertEquals(0L, remaining(0, nowWall = lastWall - 1_000, nowElapsed = 0L))
    }

    @Test
    fun `5번 틀리면 1분, 6번 2분, 7번 4분`() {
        assertEquals(60_000L, LockoutPolicy.waitMs(5))
        assertEquals(120_000L, LockoutPolicy.waitMs(6))
        assertEquals(240_000L, LockoutPolicy.waitMs(7))
        // 그 뒤에도 틀릴 때마다 두 배다.
        assertEquals(480_000L, LockoutPolicy.waitMs(8))
        assertEquals(960_000L, LockoutPolicy.waitMs(9))
        assertEquals(1_920_000L, LockoutPolicy.waitMs(10))
    }

    @Test
    fun `대기는 1시간을 넘지 않는다`() {
        // 11번째는 두 배 규칙대로면 64분(3_840_000)이지만 1시간으로 줄인다.
        assertEquals(3_600_000L, LockoutPolicy.waitMs(11))
        assertEquals(3_600_000L, LockoutPolicy.waitMs(12))
        // 아주 큰 횟수에서도 넘치지 않는다.
        assertEquals(3_600_000L, LockoutPolicy.waitMs(1_000))
        assertEquals(3_600_000L, LockoutPolicy.waitMs(Int.MAX_VALUE))
    }

    @Test
    fun `시계를 앞으로 돌려도 부팅 뒤 시간으로 잠금이 유지된다`() {
        // 5번 틀린 뒤 시계를 10시간 앞으로 돌렸지만, 실제로는 10초밖에 안 지났다.
        val remaining = remaining(
            failCount = 5,
            nowWall = lastWall + 10 * 3_600_000L,
            nowElapsed = lastElapsed + 10_000L
        )
        assertEquals(50_000L, remaining)
    }

    @Test
    fun `시계를 뒤로 돌리면 처음부터 기다린다`() {
        // 시계를 1시간 뒤로 돌리면, 실제로 20초가 지났어도 대기 전체를 다시 기다린다.
        assertEquals(
            60_000L,
            remaining(5, nowWall = lastWall - 3_600_000L, nowElapsed = lastElapsed + 20_000L)
        )
        // 아주 조금만 뒤로 돌려도 같다.
        assertEquals(
            120_000L,
            remaining(6, nowWall = lastWall - 1L, nowElapsed = lastElapsed + 100_000L)
        )
    }

    @Test
    fun `시간이 흐르면 남은 시간이 줄고 대기가 끝나면 0이다`() {
        // 막 틀린 때는 대기 전체가 남는다.
        assertEquals(60_000L, remaining(5, nowWall = lastWall, nowElapsed = lastElapsed))
        assertEquals(40_000L, remaining(5, nowWall = lastWall + 20_000L, nowElapsed = lastElapsed + 20_000L))
        assertEquals(1L, remaining(5, nowWall = lastWall + 59_999L, nowElapsed = lastElapsed + 59_999L))
        assertEquals(0L, remaining(5, nowWall = lastWall + 60_000L, nowElapsed = lastElapsed + 60_000L))
        assertEquals(0L, remaining(5, nowWall = lastWall + 600_000L, nowElapsed = lastElapsed + 600_000L))
        // 6번째는 2분이다.
        assertEquals(60_000L, remaining(6, nowWall = lastWall + 60_000L, nowElapsed = lastElapsed + 60_000L))
    }

    @Test
    fun `재부팅해서 부팅 뒤 시간이 줄었으면 벽시계로만 센다`() {
        // 재부팅하면 부팅 뒤 시간이 처음으로 돌아가므로(lastElapsed보다 작다) 쓰지 못한다.
        assertEquals(40_000L, remaining(5, nowWall = lastWall + 20_000L, nowElapsed = 1_000L))
        assertEquals(0L, remaining(5, nowWall = lastWall + 61_000L, nowElapsed = 1_000L))
        // 재부팅하면서 시계도 뒤로 돌렸다면 처음부터 기다린다.
        assertEquals(60_000L, remaining(5, nowWall = lastWall - 1L, nowElapsed = 1_000L))
    }
}
