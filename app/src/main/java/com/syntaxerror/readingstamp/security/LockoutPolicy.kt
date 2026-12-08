package com.syntaxerror.readingstamp.security

/**
 * 부모 PIN을 틀렸을 때의 잠금 대기 규칙.
 *
 * 5번 틀리면 1분, 그 뒤 틀릴 때마다 두 배로 늘어 1시간에서 멈춘다.
 * 남은 시간은 기기 시계와 부팅 뒤 시간을 함께 보고 더 긴 쪽을 쓴다. 아이가 시계를 앞으로 돌려도
 * 부팅 뒤 시간은 그대로 흐르고, 시계를 뒤로 돌리면 기다림을 처음부터 다시 한다.
 *
 * 다만 시계가 마지막 틀림보다 뒤에 있는 동안 [remainingMs]는 대기 전체를 돌려줄 뿐이라, 그대로 두면 시계가 제자리로
 * 돌아올 때까지 남은 시간이 멈춘다. 또 재부팅하면 부팅 뒤 시간을 쓸 수 없어 기기 시계만 남으므로, 재부팅한 뒤 시계를
 * 앞으로 돌리면 잠금이 일찍 풀린다. 그래서 [ParentLock]이 시계가 뒤로 갔거나 재부팅한 걸 알아본 때 마지막 틀림의 시각을
 * 지금으로 다시 잡는다. 그러면 대기가 처음부터 한 번 다시 시작하고, 그 뒤로 부팅 뒤 시간으로 줄어든다.
 */
object LockoutPolicy {

    /** 이만큼 틀리면 처음으로 잠긴다. 그보다 적게 틀린 동안은 기다리지 않는다. */
    const val LOCK_THRESHOLD = 5

    const val BASE_WAIT_MS = 60_000L
    const val MAX_WAIT_MS = 3_600_000L

    // 두 배를 6번 하면 이미 상한을 넘는다. 아주 큰 횟수에서 시프트가 넘치지 않도록 지수만 이만큼으로 자른다.
    private const val MAX_DOUBLINGS = 20

    /** 틀린 횟수가 [failCount]일 때 마지막으로 틀린 뒤 기다려야 하는 시간(ms). */
    fun waitMs(failCount: Int): Long {
        if (failCount < LOCK_THRESHOLD) return 0L
        val doublings = (failCount - LOCK_THRESHOLD).coerceAtMost(MAX_DOUBLINGS)
        return minOf(BASE_WAIT_MS shl doublings, MAX_WAIT_MS)
    }

    /**
     * 지금 더 기다려야 하는 시간(ms). 기기 시계로 센 남은 시간과 부팅 뒤 시간으로 센 남은 시간 중 큰 쪽이다.
     *
     * - 기기 시계: 지금이 마지막 틀림보다 이르면 시계를 뒤로 돌린 것이니 대기 전체가 남는다.
     * - 부팅 뒤 시간: 마지막 틀림 때보다 줄었으면 재부팅한 것이라 비교할 수 없으니 0으로 본다(그때는 기기 시계만 쓴다).
     */
    fun remainingMs(
        failCount: Int,
        lastFailWall: Long,
        lastFailElapsed: Long,
        nowWall: Long,
        nowElapsed: Long
    ): Long {
        val wait = waitMs(failCount)
        if (wait == 0L) return 0L

        val wallRemaining =
            if (nowWall < lastFailWall) wait else remainingAfter(wait, nowWall - lastFailWall)
        val elapsedRemaining =
            if (nowElapsed < lastFailElapsed) 0L else remainingAfter(wait, nowElapsed - lastFailElapsed)
        return maxOf(wallRemaining, elapsedRemaining)
    }

    private fun remainingAfter(wait: Long, passed: Long): Long = (wait - passed).coerceAtLeast(0L)
}
