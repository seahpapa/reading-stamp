package com.syntaxerror.readingstamp.security

import java.io.IOException
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 부모 PIN 잠금 시험. 가짜 저장소와 가짜 시계를 써서 Android 없이 JVM에서 돈다. */
class ParentLockTest {

    /** 저장소에 한 번 쓴 일. [kind]는 putString·putLong·putAll 중 하나다. */
    private data class Write(val kind: String, val keys: Set<String>)

    private class FakeStorage : ParentLockStorage {
        val strings = mutableMapOf<String, String>()
        val longs = mutableMapOf<String, Long>()

        /** 쓸 때마다 하나씩 쌓인다. 실패한 쓰기도 쌓인다. */
        val writes = mutableListOf<Write>()

        /** true면 모든 쓰기가 아무것도 바꾸지 않고 IOException으로 실패한다(디스크가 가득 찬 것처럼). */
        var failAllWrites = false

        private var writesUntilFailure = 0

        /** 지금부터 [n]번째 쓰기 하나만 아무것도 바꾸지 않고 IOException으로 실패하게 한다. */
        fun failWriteNumber(n: Int) {
            writesUntilFailure = n
        }

        private fun beginWrite(kind: String, keys: Set<String>) {
            writes += Write(kind, keys)
            val failsNow = failAllWrites || (writesUntilFailure > 0 && --writesUntilFailure == 0)
            if (failsNow) throw IOException("저장하지 못했다(시험)")
        }

        override fun getString(key: String): String? = strings[key]

        override fun putString(key: String, value: String?) {
            beginWrite("putString", setOf(key))
            if (value == null) strings.remove(key) else strings[key] = value
        }

        override fun getLong(key: String): Long = longs[key] ?: 0L

        override fun putLong(key: String, value: Long) {
            beginWrite("putLong", setOf(key))
            longs[key] = value
        }

        override fun putAll(strings: Map<String, String?>, longs: Map<String, Long>) {
            beginWrite("putAll", strings.keys + longs.keys)
            // 전부 쓰거나 하나도 안 쓴다. 위에서 실패하면 여기까지 오지 않는다.
            for ((key, value) in strings) {
                if (value == null) this.strings.remove(key) else this.strings[key] = value
            }
            this.longs.putAll(longs)
        }
    }

    private class FakeClock(var wall: Long, var elapsed: Long) : LockClock {
        override fun wallMs(): Long = wall

        override fun elapsedMs(): Long = elapsed

        /** 시간이 제대로 흐른다. 두 시계가 같이 간다. */
        fun advance(ms: Long) {
            wall += ms
            elapsed += ms
        }
    }

    private val storage = FakeStorage()
    private val clock = FakeClock(wall = 1_700_000_000_000L, elapsed = 10_000_000L)
    private val lock = ParentLock(storage, clock)

    private fun createPin(pin: String = PIN): String = lock.createPin(pin)

    /** 틀린 PIN을 [times]번 넣는다. */
    private fun failTimes(times: Int) = repeat(times) { lock.verifyPin(WRONG_PIN) }

    /** 같은 자리 수의 틀린 복구 코드. */
    private fun wrongRecoveryCode(code: String): String =
        ((code[0] - '0' + 1) % 10).toString() + code.substring(1)

    @Test
    fun `PIN을 만들면 복구 코드 8자리를 돌려준다`() {
        assertFalse(lock.isPinSet())

        val code = createPin()

        assertTrue(lock.isPinSet())
        assertEquals(8, code.length)
        assertTrue("숫자 8자리여야 한다", code.all { it in '0'..'9' })
        // 만든 PIN이 바로 통한다.
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `맞는 PIN은 Ok, 틀리면 남은 횟수`() {
        createPin()

        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(WRONG_PIN))
        assertEquals(VerifyResult.Wrong(3), lock.verifyPin(WRONG_PIN))
        assertEquals(VerifyResult.Wrong(2), lock.verifyPin(WRONG_PIN))
        assertEquals(VerifyResult.Wrong(1), lock.verifyPin(WRONG_PIN))
        assertEquals(0L, lock.lockRemainingMs())

        // 맞는 PIN이 횟수를 처음으로 되돌린다.
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(WRONG_PIN))
    }

    @Test
    fun `5번 틀리면 잠기고 1분 뒤 풀린다`() {
        createPin()
        failTimes(4)

        // 5번째 틀림이 바로 잠금이다. Wrong(0)이 아니다.
        assertEquals(VerifyResult.Locked(60_000L), lock.verifyPin(WRONG_PIN))
        assertEquals(60_000L, lock.lockRemainingMs())

        // 잠긴 동안은 맞는 PIN도 받지 않는다.
        clock.advance(30_000L)
        assertEquals(VerifyResult.Locked(30_000L), lock.verifyPin(PIN))
        assertEquals(30_000L, lock.lockRemainingMs())

        // 1분이 지나면 풀리고, 맞는 PIN이 통한다.
        clock.advance(30_000L)
        assertEquals(0L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `잠긴 동안의 시도는 세지 않고 풀린 뒤 틀리면 6번째로 센다`() {
        createPin()
        failTimes(5)
        assertEquals(60_000L, lock.lockRemainingMs())

        // 잠긴 동안 틀린 PIN을 아무리 눌러도 대기가 늘지 않는다.
        repeat(10) { assertEquals(VerifyResult.Locked(60_000L), lock.verifyPin(WRONG_PIN)) }

        clock.advance(60_000L)
        assertEquals(0L, lock.lockRemainingMs())
        // 풀린 뒤 처음 틀린 것은 6번째 실패라 2분, 그다음은 7번째라 4분이다.
        assertEquals(VerifyResult.Locked(120_000L), lock.verifyPin(WRONG_PIN))
        clock.advance(120_000L)
        assertEquals(VerifyResult.Locked(240_000L), lock.verifyPin(WRONG_PIN))

        // 맞는 PIN으로 풀면 횟수가 0으로 돌아온다.
        clock.advance(240_000L)
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(WRONG_PIN))
    }

    @Test
    fun `복구 코드로 새 PIN을 만들면 복구 코드도 바뀐다`() {
        val oldCode = createPin()

        val result = lock.resetWithRecovery(oldCode, "654321")
        assertTrue("복구가 되어야 한다", result is RecoveryResult.Ok)
        val newCode = (result as RecoveryResult.Ok).newRecoveryCode
        assertEquals(8, newCode.length)
        // 우연히 같은 코드가 나올 확률은 1억분의 1이다.
        assertNotEquals("새 복구 코드가 옛 코드와 같다", oldCode, newCode)

        // PIN은 새 것만 된다.
        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(PIN))
        assertEquals(VerifyResult.Ok, lock.verifyPin("654321"))

        // 옛 복구 코드는 다시 쓸 수 없다.
        assertEquals(RecoveryResult.Wrong, lock.resetWithRecovery(oldCode, "1111"))
        assertEquals(VerifyResult.Ok, lock.verifyPin("654321"))

        // 새 복구 코드는 된다. 눈으로 본 모양(4자리씩 띄어서) 그대로 넣어도 된다.
        assertTrue(lock.resetWithRecovery(RecoveryCodes.format(newCode), "2222") is RecoveryResult.Ok)
    }

    @Test
    fun `복구 코드를 틀려도 같은 횟수를 센다`() {
        val code = createPin()
        val wrongCode = wrongRecoveryCode(code)

        assertEquals(RecoveryResult.Wrong, lock.resetWithRecovery(wrongCode, "2222")) // 1번째
        // PIN 쪽에서도 이어서 센다. 두 번째 실패라 남은 횟수는 3이다.
        assertEquals(VerifyResult.Wrong(3), lock.verifyPin(WRONG_PIN)) // 2번째
        assertEquals(RecoveryResult.Wrong, lock.resetWithRecovery(wrongCode, "2222")) // 3번째
        assertEquals(RecoveryResult.Wrong, lock.resetWithRecovery(wrongCode, "2222")) // 4번째
        // 5번째는 복구 코드라도 잠근다.
        assertEquals(RecoveryResult.Locked(60_000L), lock.resetWithRecovery(wrongCode, "2222"))

        // 같은 잠금이 PIN에도 복구 코드에도 걸려서, 맞는 PIN이나 맞는 코드도 받지 않는다.
        assertEquals(VerifyResult.Locked(60_000L), lock.verifyPin(PIN))
        assertEquals(RecoveryResult.Locked(60_000L), lock.resetWithRecovery(code, "2222"))

        // 풀린 뒤에는 맞는 복구 코드가 통한다.
        clock.advance(60_000L)
        assertTrue(lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok)
        assertEquals(VerifyResult.Ok, lock.verifyPin("2222"))
    }

    @Test
    fun `맞는 복구 코드도 틀린 횟수를 0으로 되돌린다`() {
        val code = createPin()
        failTimes(3)

        assertTrue(lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok)

        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(WRONG_PIN))
    }

    @Test
    fun `자리가 안 맞거나 비어 있는 PIN과 복구 코드도 틀린 것으로 센다`() {
        createPin()

        assertEquals(RecoveryResult.Wrong, lock.resetWithRecovery("", "2222"))
        assertEquals(RecoveryResult.Wrong, lock.resetWithRecovery("1234", "2222"))
        assertEquals(RecoveryResult.Wrong, lock.resetWithRecovery("abc", "2222"))
        assertEquals(VerifyResult.Wrong(1), lock.verifyPin("12"))
        // 아주 긴 입력도 그냥 틀린 것이다.
        assertEquals(VerifyResult.Locked(60_000L), lock.verifyPin("1".repeat(10_000)))
    }

    @Test
    fun `새 PIN이 규칙에 안 맞으면 거절하고 틀린 횟수에는 넣지 않는다`() {
        // 아직 PIN이 없을 때
        val tooShort = assertThrows(IllegalArgumentException::class.java) { lock.createPin("123") }
        assertFalse("오류 메시지에 PIN이 들어가면 안 된다", tooShort.message.orEmpty().contains("123"))
        assertFalse(lock.isPinSet())
        assertTrue(storage.strings.isEmpty())

        val code = createPin()
        assertThrows(IllegalArgumentException::class.java) { lock.changePin(PIN, "12a4") }
        assertThrows(IllegalArgumentException::class.java) { lock.resetWithRecovery(code, "1234567") }
        assertThrows(IllegalArgumentException::class.java) { lock.resetWithRecovery(code, "") }

        // 어느 쪽도 횟수를 세지 않았고, PIN도 복구 코드도 그대로다.
        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(WRONG_PIN))
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
        assertTrue(lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok)
    }

    @Test
    fun `PIN이 이미 있으면 createPin은 거절하고 있던 PIN을 그대로 둔다`() {
        val code = createPin()

        assertThrows(IllegalStateException::class.java) { lock.createPin("4321") }

        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
        assertTrue(lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok)
    }

    @Test
    fun `PIN이 아직 없으면 확인·바꾸기·복구는 거절한다`() {
        assertThrows(IllegalStateException::class.java) { lock.verifyPin(PIN) }
        assertThrows(IllegalStateException::class.java) { lock.changePin(PIN, "4321") }
        assertThrows(IllegalStateException::class.java) { lock.resetWithRecovery("12345678", "4321") }
        assertEquals(0L, lock.lockRemainingMs())
        assertFalse(lock.isPinSet())
    }

    @Test
    fun `PIN을 바꾸면 새 PIN만 되고 복구 코드는 그대로다`() {
        val code = createPin()

        assertEquals(VerifyResult.Ok, lock.changePin(PIN, "654321"))

        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(PIN))
        assertEquals(VerifyResult.Ok, lock.verifyPin("654321"))
        // 복구 코드는 바뀌지 않았다. 처음 받은 코드로 되살릴 수 있다.
        assertTrue(lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok)
    }

    @Test
    fun `PIN을 바꿀 때 지금 PIN이 틀리면 횟수에 넣고 PIN은 그대로다`() {
        createPin()

        assertEquals(VerifyResult.Wrong(4), lock.changePin(WRONG_PIN, "654321"))
        assertEquals(VerifyResult.Wrong(3), lock.changePin(WRONG_PIN, "654321"))
        // 바뀌지 않았다.
        assertEquals(VerifyResult.Wrong(2), lock.verifyPin("654321"))
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `잠겨 있으면 PIN을 바꿀 수 없다`() {
        createPin()
        failTimes(5)

        assertEquals(VerifyResult.Locked(60_000L), lock.changePin(PIN, "654321"))

        clock.advance(60_000L)
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `저장소에는 정해진 키로 소금과 해시만 남고 PIN과 복구 코드는 없다`() {
        val code = createPin("123456")
        val decoder = Base64.getDecoder()

        assertEquals(setOf("pin_salt", "pin_hash", "recovery_salt", "recovery_hash"), storage.strings.keys)
        // 소금 16바이트, 해시 32바이트(256비트)를 Base64로 담는다. 줄바꿈은 없다.
        val pinSalt = decoder.decode(storage.strings.getValue("pin_salt"))
        val pinHash = decoder.decode(storage.strings.getValue("pin_hash"))
        val recoverySalt = decoder.decode(storage.strings.getValue("recovery_salt"))
        val recoveryHash = decoder.decode(storage.strings.getValue("recovery_hash"))
        assertEquals(16, pinSalt.size)
        assertEquals(32, pinHash.size)
        assertEquals(16, recoverySalt.size)
        assertEquals(32, recoveryHash.size)
        assertTrue(storage.strings.values.none { '\n' in it || '\r' in it })
        // 소금은 PIN용과 복구 코드용이 따로다.
        assertFalse(pinSalt.contentEquals(recoverySalt))

        // 날것의 PIN과 복구 코드는 값 어디에도 없다.
        assertTrue(storage.strings.values.none { it == "123456" || it == code })
        // 저장된 해시는 PIN·복구 코드를 같은 소금으로 해시한 값이다(저장 형식).
        assertArrayEquals(PinHasher.hash("123456", pinSalt), pinHash)
        assertArrayEquals(PinHasher.hash(code, recoverySalt), recoveryHash)
    }

    @Test
    fun `틀리면 횟수와 그때의 두 시계를 저장하고 맞으면 횟수만 0으로 한다`() {
        createPin()
        clock.wall = 1_700_000_123_000L
        clock.elapsed = 777_000L

        lock.verifyPin(WRONG_PIN)

        assertEquals(1L, storage.longs["fail_count"])
        assertEquals(1_700_000_123_000L, storage.longs["last_fail_wall"])
        assertEquals(777_000L, storage.longs["last_fail_elapsed"])

        lock.verifyPin(PIN)

        assertEquals(0L, storage.longs["fail_count"])
        assertEquals(setOf("fail_count", "last_fail_wall", "last_fail_elapsed"), storage.longs.keys)
    }

    @Test
    fun `시계를 앞으로 돌려도 잠금이 풀리지 않는다`() {
        createPin()
        failTimes(5)

        // 시계를 10시간 앞으로 돌렸지만 실제로는 10초가 지났다.
        clock.wall += 10 * 3_600_000L
        clock.elapsed += 10_000L

        assertEquals(50_000L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Locked(50_000L), lock.verifyPin(PIN))
    }

    @Test
    fun `시계를 뒤로 돌리면 잠금을 처음부터 기다린다`() {
        createPin()
        failTimes(5)

        clock.wall -= 3_600_000L
        clock.elapsed += 30_000L

        assertEquals(60_000L, lock.lockRemainingMs())
    }

    @Test
    fun `재부팅하면 잠금을 처음부터 한 번 다시 기다리고 그 일은 틀린 횟수에 넣지 않는다`() {
        createPin()
        failTimes(5)

        // 20초 뒤 재부팅했다. 부팅 뒤 시간이 처음으로 돌아가 마지막 틀림 때와 비교할 수 없다(Ruling R48).
        clock.wall += 20_000L
        clock.elapsed = 5_000L

        assertEquals(60_000L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Locked(60_000L), lock.verifyPin(PIN))
        assertEquals(5L, storage.longs["fail_count"])
        // 그 뒤로는 부팅 뒤 시간으로 줄어든다.
        clock.advance(25_000L)
        assertEquals(35_000L, lock.lockRemainingMs())
    }

    @Test
    fun `재부팅한 뒤 시계를 앞으로 돌려도 잠금이 일찍 풀리지 않는다`() {
        createPin()
        failTimes(5)

        // 아이가 기기를 다시 켜고 시계를 몇 시간 앞으로 돌렸다. 실제로는 10초가 지났다.
        clock.elapsed = 5_000L
        clock.wall += 5 * 3_600_000L

        assertEquals(60_000L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Locked(60_000L), lock.verifyPin(PIN))

        // 시계를 더 돌려도 부팅 뒤 시간으로만 줄어든다.
        clock.elapsed += 20_000L
        clock.wall += 10 * 3_600_000L
        assertEquals(40_000L, lock.lockRemainingMs())
        clock.advance(40_000L)
        assertEquals(0L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `재부팅을 알아봤는데 저장이 안 되면 대기 전체를 돌려준다`() {
        createPin()
        failTimes(5)
        clock.elapsed = 5_000L
        clock.wall += 5 * 3_600_000L
        storage.failAllWrites = true // 재부팅을 알아봐도 마지막 틀림의 시각을 다시 잡아 둘 수 없다.

        assertEquals(60_000L, lock.lockRemainingMs())

        // 저장이 되살아나면 그때 다시 잡고 줄어들기 시작한다.
        storage.failAllWrites = false
        assertEquals(60_000L, lock.lockRemainingMs())
        clock.advance(10_000L)
        assertEquals(50_000L, lock.lockRemainingMs())
    }

    @Test
    fun `시계를 뒤로 돌린 걸 알아본 뒤로는 남은 시간이 줄어든다`() {
        createPin()
        failTimes(5)

        // 시계를 1시간 뒤로 돌린다. 알아본 때는 대기 전체가 남는다.
        clock.wall -= 3_600_000L
        clock.elapsed += 5_000L
        assertEquals(60_000L, lock.lockRemainingMs())

        // 그때부터 다시 센다. 시계는 아직 마지막 틀림보다 이르지만 남은 시간은 멈추지 않고 줄어든다.
        clock.advance(20_000L)
        assertEquals(40_000L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Locked(40_000L), lock.verifyPin(PIN))

        clock.advance(40_000L)
        assertEquals(0L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `시계를 뒤로 돌린 걸 알아본 뒤 앞으로 돌려도 알아본 때부터 센 부팅 뒤 시간만큼은 기다린다`() {
        createPin()
        failTimes(5)

        clock.wall -= 3_600_000L
        clock.elapsed += 5_000L
        assertEquals(60_000L, lock.lockRemainingMs()) // 알아봤다. 여기서부터 다시 센다.

        // 이번에는 시계를 10시간 앞으로 돌렸지만 실제로는 10초가 지났다.
        clock.wall += 10 * 3_600_000L
        clock.elapsed += 10_000L

        assertEquals(50_000L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Locked(50_000L), lock.verifyPin(PIN))
    }

    @Test
    fun `시계를 뒤로 돌렸다가 아무도 보기 전에 앞으로 돌려도 부팅 뒤 시간보다 일찍 풀리지 않는다`() {
        createPin()
        failTimes(5)

        // 잠금 시간을 읽거나 시도하는 사람이 없는 동안 시계가 뒤로 갔다가 앞으로 간다.
        clock.wall -= 3_600_000L
        clock.elapsed += 5_000L
        clock.wall += 10 * 3_600_000L
        clock.elapsed += 10_000L

        // 부팅 뒤 시간으로는 마지막 틀림에서 15초가 지났다.
        assertEquals(45_000L, lock.lockRemainingMs())
    }

    @Test
    fun `시계를 뒤로 돌린 걸 알아보는 일은 틀린 횟수에 넣지 않는다`() {
        createPin()
        failTimes(5)

        clock.wall -= 3_600_000L
        assertEquals(60_000L, lock.lockRemainingMs())
        // 잠겨 있으니 이 시도도 세지 않는다.
        assertEquals(VerifyResult.Locked(60_000L), lock.verifyPin(WRONG_PIN))
        assertEquals(5L, storage.longs["fail_count"])

        // 대기가 끝난 뒤 처음 틀린 것은 6번째 실패다. 7번째가 아니다.
        clock.advance(60_000L)
        assertEquals(VerifyResult.Locked(120_000L), lock.verifyPin(WRONG_PIN))
        assertEquals(6L, storage.longs["fail_count"])
    }

    @Test
    fun `날짜를 앞으로 돌려 놓고 틀린 뒤 날짜가 제자리로 돌아와도 잠금이 얼어붙지 않는다`() {
        val code = createPin()
        val start = clock.wall
        // 아이가 날짜를 30일 앞으로 돌리고 5번 틀린다. 마지막 틀림의 날짜가 30일 뒤로 저장된다.
        clock.wall = start + 30 * 86_400_000L
        failTimes(5)

        // 실제로는 1분이 지났고, 자동 시간이 날짜를 제자리로 돌려 놓는다.
        clock.elapsed += 60_000L
        clock.wall = start + 60_000L

        // 시계가 뒤로 간 걸 알아보면 대기 전체가 한 번 다시 시작한다. 복구 코드도 같은 잠금에 걸린다.
        assertEquals(RecoveryResult.Locked(60_000L), lock.resetWithRecovery(code, "2222"))
        // 그 뒤로는 30일을 기다리지 않고 줄어든다.
        clock.advance(60_000L)
        assertEquals(0L, lock.lockRemainingMs())
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `저장이 안 돼도 잠금 시간은 던지지 않고 읽히며 되살아나면 그때 줄기 시작한다`() {
        createPin()
        failTimes(5)
        clock.wall -= 3_600_000L
        storage.failAllWrites = true // 시계가 뒤로 간 걸 알아봐도 다시 잡아 둘 수 없다.

        assertEquals(60_000L, lock.lockRemainingMs())

        storage.failAllWrites = false
        assertEquals(60_000L, lock.lockRemainingMs())
        clock.advance(10_000L)
        assertEquals(50_000L, lock.lockRemainingMs())
    }

    @Test
    fun `PIN을 만들고 바꾸고 복구하는 일은 저장소에 한 번에 쓴다`() {
        val code = createPin()
        // 복구 코드 한 쌍, PIN 한 쌍, 틀린 횟수 0이 쓰기 한 번이다.
        assertEquals(1, storage.writes.size)
        assertEquals("putAll", storage.writes[0].kind)
        assertTrue(storage.writes[0].keys.containsAll(setOf("recovery_salt", "recovery_hash", "pin_salt", "pin_hash")))

        storage.writes.clear()
        assertEquals(VerifyResult.Ok, lock.changePin(PIN, "654321"))
        assertEquals(1, storage.writes.size)
        assertEquals("putAll", storage.writes[0].kind)
        assertTrue(storage.writes[0].keys.containsAll(setOf("pin_salt", "pin_hash")))

        storage.writes.clear()
        assertTrue(lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok)
        assertEquals(1, storage.writes.size)
        assertEquals("putAll", storage.writes[0].kind)
        assertTrue(
            storage.writes[0].keys.containsAll(setOf("pin_salt", "pin_hash", "recovery_salt", "recovery_hash"))
        )
    }

    @Test
    fun `틀린 시도는 횟수와 두 시각을 저장소에 한 번에 쓴다`() {
        createPin()
        storage.writes.clear()

        lock.verifyPin(WRONG_PIN)

        assertEquals(
            listOf(Write("putAll", setOf("fail_count", "last_fail_wall", "last_fail_elapsed"))),
            storage.writes
        )
    }

    @Test
    fun `맞는 PIN이 처음부터 틀린 횟수 0이면 저장소에 쓰지 않는다`() {
        createPin()
        storage.writes.clear()

        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))

        assertTrue(storage.writes.isEmpty())
    }

    @Test
    fun `처음 PIN을 만들다가 저장이 끊기면 PIN이 없는 채로 남아 다시 만들 수 있다`() {
        for (failAt in 1..6) {
            val storage = FakeStorage()
            val lock = ParentLock(storage, FakeClock(wall = 1_700_000_000_000L, elapsed = 10_000_000L))
            storage.failWriteNumber(failAt)

            val created = try {
                lock.createPin(PIN)
                true
            } catch (e: IOException) {
                false
            }
            storage.failWriteNumber(0) // 쓰기가 더 없어서 안 터진 실패가 뒤로 새지 않게 끈다.

            if (!created) {
                assertFalse("쓰기 ${failAt}번째가 실패했는데 PIN이 있다", lock.isPinSet())
                lock.createPin(PIN)
            }
            assertEquals("쓰기 ${failAt}번째가 실패한 뒤", VerifyResult.Ok, lock.verifyPin(PIN))
        }
    }

    @Test
    fun `PIN을 바꾸다가 저장이 끊겨도 옛 PIN이나 새 PIN 중 하나는 통하고 복구 코드는 그대로다`() {
        for (failAt in 1..4) {
            val storage = FakeStorage()
            val lock = ParentLock(storage, FakeClock(wall = 1_700_000_000_000L, elapsed = 10_000_000L))
            val code = lock.createPin(PIN)
            storage.failWriteNumber(failAt)

            try {
                lock.changePin(PIN, "654321")
            } catch (e: IOException) {
                // 저장이 끊겼다.
            }
            storage.failWriteNumber(0) // 쓰기가 더 없어서 안 터진 실패가 뒤로 새지 않게 끈다.

            val oldWorks = lock.verifyPin(PIN) == VerifyResult.Ok
            val newWorks = lock.verifyPin("654321") == VerifyResult.Ok
            assertTrue("쓰기 ${failAt}번째가 실패한 뒤 옛 PIN도 새 PIN도 안 통한다", oldWorks || newWorks)
            assertTrue(
                "쓰기 ${failAt}번째가 실패한 뒤 복구 코드가 안 통한다",
                lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok
            )
        }
    }

    @Test
    fun `복구하다가 저장이 끊기면 아무것도 바뀌지 않아 옛 PIN과 옛 복구 코드가 그대로다`() {
        for (failAt in 1..6) {
            val storage = FakeStorage()
            val lock = ParentLock(storage, FakeClock(wall = 1_700_000_000_000L, elapsed = 10_000_000L))
            val code = lock.createPin(PIN)
            storage.failWriteNumber(failAt)

            val result = try {
                lock.resetWithRecovery(code, "654321")
            } catch (e: IOException) {
                null
            }
            storage.failWriteNumber(0) // 쓰기가 더 없어서 안 터진 실패가 뒤로 새지 않게 끈다.

            if (result == null) {
                // 결과가 안 나갔으면 못 쓴 일은 없던 일이다.
                assertEquals("쓰기 ${failAt}번째 실패 뒤 옛 PIN", VerifyResult.Ok, lock.verifyPin(PIN))
                assertTrue(
                    "쓰기 ${failAt}번째 실패 뒤 옛 복구 코드",
                    lock.resetWithRecovery(code, "2222") is RecoveryResult.Ok
                )
            } else {
                // 끝까지 쓰였으면 새 PIN과 새 복구 코드가 온전하다.
                val newCode = (result as RecoveryResult.Ok).newRecoveryCode
                assertEquals("쓰기 ${failAt}번째에서 성공한 뒤 새 PIN", VerifyResult.Ok, lock.verifyPin("654321"))
                assertTrue(
                    "쓰기 ${failAt}번째에서 성공한 뒤 새 복구 코드",
                    lock.resetWithRecovery(newCode, "2222") is RecoveryResult.Ok
                )
            }
        }
    }

    @Test
    fun `PIN을 바꾸는 데 성공하면 틀린 횟수도 0으로 돌아온다`() {
        createPin()
        failTimes(3)

        assertEquals(VerifyResult.Ok, lock.changePin(PIN, "654321"))

        assertEquals(VerifyResult.Wrong(4), lock.verifyPin(WRONG_PIN))
    }

    @Test
    fun `시계가 뒤에 있어도 잠기지 않았으면 마지막 틀림의 시각을 다시 잡지 않는다`() {
        createPin()
        // 아이가 날짜를 30일 앞으로 돌리고 4번만 틀린다. 아직 잠기지 않았다.
        val start = clock.wall
        clock.wall = start + 30 * 86_400_000L
        failTimes(4)
        clock.wall = start // 날짜가 제자리로 돌아왔다.
        storage.writes.clear()

        assertEquals(0L, lock.lockRemainingMs())

        assertTrue(storage.writes.isEmpty())
    }

    @Test
    fun `저장이 안 되면 PIN을 만들었다고 하지 않는다`() {
        storage.failAllWrites = true

        assertThrows(IOException::class.java) { lock.createPin(PIN) }

        assertFalse(lock.isPinSet())
    }

    @Test
    fun `저장이 안 되면 틀린 시도는 틀렸다는 결과 대신 예외를 던진다`() {
        val code = createPin()
        storage.failAllWrites = true

        assertThrows(IOException::class.java) { lock.verifyPin(WRONG_PIN) }
        assertThrows(IOException::class.java) { lock.changePin(WRONG_PIN, "654321") }
        assertThrows(IOException::class.java) { lock.resetWithRecovery(wrongRecoveryCode(code), "2222") }
        // 새 PIN이나 새 복구 코드를 못 쓰면 바뀌었다고 하지 않는다.
        assertThrows(IOException::class.java) { lock.changePin(PIN, "654321") }
        assertThrows(IOException::class.java) { lock.resetWithRecovery(code, "2222") }

        // 저장이 되살아나면 아무것도 바뀌지 않은 채다.
        storage.failAllWrites = false
        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))
    }

    @Test
    fun `맞는 PIN은 틀린 횟수를 0으로 되돌리는 쓰기가 실패해도 열어 준다`() {
        createPin()
        failTimes(2)
        storage.failAllWrites = true

        assertEquals(VerifyResult.Ok, lock.verifyPin(PIN))

        // 못 지운 횟수는 그대로 남아 더 엄격한 쪽이다.
        storage.failAllWrites = false
        assertEquals(VerifyResult.Wrong(2), lock.verifyPin(WRONG_PIN))
    }

    @Test
    fun `잠금은 저장소에 남아 앱을 다시 켜도 이어진다`() {
        createPin()
        failTimes(5)

        val reopened = ParentLock(storage, clock)

        assertTrue(reopened.isPinSet())
        assertEquals(60_000L, reopened.lockRemainingMs())
        assertEquals(VerifyResult.Locked(60_000L), reopened.verifyPin(PIN))
        clock.advance(60_000L)
        assertEquals(VerifyResult.Ok, reopened.verifyPin(PIN))
    }

    @Test
    fun `저장된 횟수가 아주 커도 넘쳐서 잠금이 풀리지 않는다`() {
        createPin()
        // 횟수가 Int 끝까지 쌓였고 마지막 틀림은 한참 전이라 대기는 끝난 상태다.
        storage.longs["fail_count"] = Int.MAX_VALUE.toLong()
        storage.longs["last_fail_wall"] = clock.wall - 7_200_000L
        storage.longs["last_fail_elapsed"] = clock.elapsed - 7_200_000L
        assertEquals(0L, lock.lockRemainingMs())

        assertEquals(VerifyResult.Locked(3_600_000L), lock.verifyPin(WRONG_PIN))
    }

    @Test
    fun `복구 코드가 든 결과는 문자열로 찍어도 코드가 보이지 않는다`() {
        val code = createPin()

        val result = lock.resetWithRecovery(code, "2222") as RecoveryResult.Ok

        assertFalse(result.toString().contains(result.newRecoveryCode))
    }

    private companion object {
        const val PIN = "1234"
        const val WRONG_PIN = "9999"
    }
}
