package com.syntaxerror.readingstamp.ui.parent

import com.syntaxerror.readingstamp.security.LockClock
import com.syntaxerror.readingstamp.security.ParentLockStorage
import java.io.IOException

/** 시험용 부모 PIN(4자리). */
internal const val TEST_PIN = "1357"

/**
 * 메모리에만 두는 부모 잠금 저장소.
 * [failWrites]가 true면 디스크가 가득 찬 것처럼 모든 쓰기가 아무것도 바꾸지 않고 [IOException]으로 실패한다.
 */
internal class MemoryLockStorage : ParentLockStorage {
    private val strings = mutableMapOf<String, String>()
    private val longs = mutableMapOf<String, Long>()

    var failWrites = false

    override fun getString(key: String): String? = strings[key]

    override fun getLong(key: String): Long = longs[key] ?: 0L

    override fun putString(key: String, value: String?) = putAll(strings = mapOf(key to value))

    override fun putLong(key: String, value: Long) = putAll(longs = mapOf(key to value))

    override fun putAll(strings: Map<String, String?>, longs: Map<String, Long>) {
        if (failWrites) throw IOException("저장하지 못했다(시험)")
        for ((key, value) in strings) {
            if (value == null) this.strings.remove(key) else this.strings[key] = value
        }
        this.longs.putAll(longs)
    }
}

/** 기기 시계와 부팅 뒤 시간이 [now](ms)를 따라 같이 가는 가짜 시계. */
internal class FollowingLockClock(private val now: () -> Long) : LockClock {
    override fun wallMs(): Long = 1_700_000_000_000L + now()

    override fun elapsedMs(): Long = 10_000_000L + now()
}

/** [code]와 모든 자리가 다른 8자리 코드(각 자리에 1을 더한다). */
internal fun otherCode(code: String): String =
    code.map { digit -> '0' + (digit - '0' + 1) % 10 }.joinToString("")
