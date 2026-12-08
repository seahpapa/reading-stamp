package com.syntaxerror.readingstamp.security

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.io.IOException
import java.util.Base64

/**
 * [ParentLock]이 값을 두는 곳.
 *
 * 쓰기는 디스크까지 쓰고 돌아오며, 쓰지 못하면 [IOException]을 던진다. 던졌다면 그 쓰기는 없던 일이다.
 * 같이 바뀌어야 하는 값(소금과 해시, 틀린 횟수와 그때의 시각)은 [putAll]로 한 번에 쓴다. 따로 쓰면 그 사이에
 * 끊겼을 때 반쪽만 남는다.
 */
interface ParentLockStorage {
    fun getString(key: String): String?

    /** [value]가 null이면 그 키를 지운다. */
    fun putString(key: String, value: String?)

    /** 값이 없으면 0. */
    fun getLong(key: String): Long

    fun putLong(key: String, value: Long)

    /** 여러 값을 한 번에 쓴다. 전부 쓰이거나 하나도 안 쓰이거나다. [strings]에서 값이 null인 키는 지운다. */
    fun putAll(strings: Map<String, String?> = emptyMap(), longs: Map<String, Long> = emptyMap())
}

/**
 * 진짜 저장소. 앱 안쪽 SharedPreferences 파일 `parent_lock`이다.
 *
 * 쓸 때마다 편집 한 번에 `commit()` 한 번으로 디스크까지 쓰고 돌아온다. 틀린 횟수는 앱을 강제로 끝내도 되돌려지면
 * 안 되는 값이라서 나중에 쓰는 `apply()`를 쓰지 않는다. 쓰는 일이 드물고 작아서 비용은 무시할 만하다.
 *
 * `commit()`이 false(디스크에 못 씀)면 [IOException]을 던진다. 이때 SharedPreferences는 파일은 그대로 두고 메모리에만
 * 새 값을 남기는데, 그러면 던진 쓰기의 값이 이 프로세스에서만 보이는 반쪽 상태가 되므로 메모리도 옛 값으로 되돌린다.
 */
class SharedPrefsParentLockStorage internal constructor(private val prefs: SharedPreferences) : ParentLockStorage {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun getLong(key: String): Long = prefs.getLong(key, 0L)

    override fun putString(key: String, value: String?) = putAll(strings = mapOf(key to value))

    override fun putLong(key: String, value: Long) = putAll(longs = mapOf(key to value))

    @Synchronized
    override fun putAll(strings: Map<String, String?>, longs: Map<String, Long>) {
        if (strings.isEmpty() && longs.isEmpty()) return

        // 못 썼을 때 메모리를 되돌릴 수 있게 옛 값을 적어 둔다. 숫자는 키가 없던 것(null)과 0을 구별한다.
        val oldStrings = strings.keys.associateWith { prefs.getString(it, null) }
        val oldLongs = longs.keys.associateWith { if (prefs.contains(it)) prefs.getLong(it, 0L) else null }

        val editor = prefs.edit()
        for ((key, value) in strings) {
            if (value == null) editor.remove(key) else editor.putString(key, value)
        }
        for ((key, value) in longs) editor.putLong(key, value)
        if (editor.commit()) return

        val undo = prefs.edit()
        for ((key, old) in oldStrings) {
            if (old == null) undo.remove(key) else undo.putString(key, old)
        }
        for ((key, old) in oldLongs) {
            if (old == null) undo.remove(key) else undo.putLong(key, old)
        }
        undo.apply()
        throw IOException("부모 잠금 값을 디스크에 쓰지 못했다")
    }

    private companion object {
        const val PREFS_NAME = "parent_lock"
    }
}

/** 잠금이 보는 두 시계. 둘을 함께 봐야 시계를 만져서 대기를 건너뛰지 못한다([LockoutPolicy.remainingMs]). */
interface LockClock {
    /** 기기 시계. 사용자가 바꿀 수 있다. */
    fun wallMs(): Long

    /** 부팅 뒤 지난 시간. 잠자는 동안도 세고 시계를 바꿔도 변하지 않는다. 재부팅하면 처음으로 돌아간다. */
    fun elapsedMs(): Long
}

/** 진짜 시계. `uptimeMillis`는 잠자는 동안 서므로 `elapsedRealtime`을 쓴다. */
object SystemLockClock : LockClock {
    override fun wallMs(): Long = System.currentTimeMillis()

    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
}

/** [ParentLock.verifyPin]·[ParentLock.changePin]의 결과. */
sealed interface VerifyResult {
    data object Ok : VerifyResult

    /** 틀렸다. [attemptsBeforeLock]번 더 틀리면 잠긴다(첫 틀림이면 4). */
    data class Wrong(val attemptsBeforeLock: Int) : VerifyResult

    /** 잠겨 있다. [waitMs] 뒤에 다시 넣을 수 있다. 5번째로 틀려서 막 잠긴 때도 이 결과다. */
    data class Locked(val waitMs: Long) : VerifyResult
}

/** [ParentLock.resetWithRecovery]의 결과. */
sealed interface RecoveryResult {
    /** PIN을 새로 만들었다. [newRecoveryCode]는 지금 한 번만 보여 준다. 문자열로 찍어도 코드가 새지 않게 가린다. */
    data class Ok(val newRecoveryCode: String) : RecoveryResult {
        override fun toString(): String = "Ok(newRecoveryCode=****)"
    }

    data object Wrong : RecoveryResult

    data class Locked(val waitMs: Long) : RecoveryResult
}

/**
 * 부모 PIN과 복구 코드 잠금.
 *
 * - PIN(숫자 4~6자리)과 복구 코드(숫자 8자리)는 소금을 쳐서 해시만 저장한다. 그대로 저장하거나 찍지 않는다.
 * - PIN과 복구 코드 시도는 같은 틀린 횟수를 센다. 5번째 틀림부터 잠기고, 잠긴 동안의 시도는 맞든 틀리든
 *   세지 않고 [VerifyResult.Locked]·[RecoveryResult.Locked]를 돌려준다([LockoutPolicy]). 맞으면 횟수가 0으로 돌아온다.
 * - 같이 바뀌어야 하는 값은 [ParentLockStorage.putAll] 한 번으로 쓴다. 못 쓰면 [IOException]을 던지고 결과를 돌려주지
 *   않는다. 못 적은 틀림을 `Wrong`으로 내보내면 앱을 끄고 다시 해서 횟수를 되돌릴 수 있기 때문이다. 던졌다면 아무것도
 *   바뀌지 않은 것이다. 하나만 다르다. 맞는 PIN을 받은 뒤 틀린 횟수를 0으로 되돌리는 쓰기는 못 써도 열어 준다(횟수가
 *   남는 쪽이 더 엄격하다).
 * - PBKDF2 계산과 디스크 쓰기를 하니 메인 스레드 밖에서 부른다. [lockRemainingMs]도 시도와 같은 모니터를 쓴다.
 * - 부른 쪽의 잘못은 예외로 알린다. 이때는 틀린 횟수에 넣지 않는다. 새 PIN이 규칙([PinRules.isValidPin])에 안 맞으면
 *   [IllegalArgumentException], PIN이 없는데 확인·바꾸기·복구를 부르거나 이미 있는데 [createPin]을 부르면
 *   [IllegalStateException]이다. 먼저 [isPinSet]과 [PinRules.isValidPin]으로 확인한다.
 */
class ParentLock(
    private val storage: ParentLockStorage,
    private val clock: LockClock
) {

    /** 한 번의 시도를 따져 본 결과. */
    private sealed interface Outcome {
        data object Passed : Outcome
        data class Failed(val attemptsBeforeLock: Int) : Outcome
        data class Locked(val waitMs: Long) : Outcome
    }

    /** 저장할 소금과 해시(Base64). */
    private class StoredSecret(val salt: String, val hash: String)

    /** PIN이 이미 만들어져 있는가. 없으면 먼저 [createPin]으로 만든다. */
    fun isPinSet(): Boolean =
        storage.getString(KEY_PIN_SALT) != null && storage.getString(KEY_PIN_HASH) != null

    /** 처음 PIN을 만들고 새 복구 코드를 돌려준다. 복구 코드는 이때 한 번만 알 수 있다. */
    @Synchronized
    fun createPin(pin: String): String {
        requireValidNewPin(pin)
        check(!isPinSet()) { "PIN이 이미 있다. 바꾸려면 changePin이나 resetWithRecovery를 쓴다" }

        val code = RecoveryCodes.generate()
        val recoverySecret = protect(code)
        val pinSecret = protect(pin)
        // 복구 코드 한 쌍, PIN 한 쌍, 틀린 횟수 0을 한 번에 쓴다. 못 쓰면 던지고 PIN이 없는 채로 남는다.
        storage.putAll(
            strings = recoverySecret.asRecovery() + pinSecret.asPin(),
            longs = mapOf(KEY_FAIL_COUNT to 0L)
        )
        return code
    }

    /** PIN을 확인한다. 맞으면 [VerifyResult.Ok]이고 틀린 횟수를 0으로 되돌린다. 틀리면 횟수를 하나 센다. */
    @Synchronized
    fun verifyPin(pin: String): VerifyResult {
        checkPinSet()
        return attemptPin(pin) { resetFailuresIfAny() }
    }

    /**
     * 복구 코드로 PIN을 새로 만든다. 성공하면 복구 코드도 새로 바뀌고, 새 코드는 [RecoveryResult.Ok]로 돌려준다.
     * 옛 복구 코드는 더 쓸 수 없다.
     */
    @Synchronized
    fun resetWithRecovery(code: String, newPin: String): RecoveryResult {
        requireValidNewPin(newPin)
        checkPinSet()
        return when (val outcome = runAttempt { recoveryMatches(code) }) {
            Outcome.Passed -> {
                val newCode = RecoveryCodes.generate()
                val pinSecret = protect(newPin)
                val recoverySecret = protect(newCode)
                // 새 PIN, 새 복구 코드, 틀린 횟수 0을 한 번에 쓴다. 못 쓰면 던지고 옛 PIN과 옛 복구 코드가 그대로다.
                storage.putAll(
                    strings = pinSecret.asPin() + recoverySecret.asRecovery(),
                    longs = mapOf(KEY_FAIL_COUNT to 0L)
                )
                RecoveryResult.Ok(newCode)
            }
            is Outcome.Failed -> RecoveryResult.Wrong
            is Outcome.Locked -> RecoveryResult.Locked(outcome.waitMs)
        }
    }

    /** 지금 PIN을 확인하고 새 PIN으로 바꾼다. 복구 코드는 그대로다. 지금 PIN이 틀리면 [verifyPin]처럼 센다. */
    @Synchronized
    fun changePin(oldPin: String, newPin: String): VerifyResult {
        requireValidNewPin(newPin)
        checkPinSet()
        return attemptPin(oldPin) {
            // 새 PIN과 틀린 횟수 0을 한 번에 쓴다. 못 쓰면 던지고 옛 PIN이 그대로다.
            storage.putAll(strings = protect(newPin).asPin(), longs = mapOf(KEY_FAIL_COUNT to 0L))
        }
    }

    /**
     * 잠금이 앞으로 몇 ms 더 남았는가. 잠겨 있지 않으면 0.
     *
     * 잠겨 있는데 두 시계 가운데 하나라도 마지막 틀림 때와 비교할 수 없으면 마지막 틀림의 두 시각을 지금으로 다시 잡는다.
     * 틀린 횟수는 그대로다. 그러면 대기 전체가 한 번 다시 시작하고 그 뒤로 부팅 뒤 시간으로 줄어든다.
     * - 기기 시계가 마지막 틀림 때보다 이르다(시계를 뒤로 돌렸다, Ruling R19). 다시 잡지 않으면 시계가 제자리로 돌아올
     *   때까지 남은 시간이 대기 전체에서 멈춰 있게 된다([LockoutPolicy.remainingMs]).
     * - 부팅 뒤 시간이 마지막 틀림 때보다 작다(재부팅했다, Ruling R48). 재부팅하면 부팅 뒤 시간을 쓸 수 없어 기기 시계만
     *   남는데, 다시 잡지 않으면 재부팅한 뒤 시계를 앞으로 돌려 잠금을 일찍 풀 수 있다. 재부팅 전에 이미 끝난 잠금인지는
     *   알 수 없으므로, 재부팅하면 부모님도 대기 전체를 한 번 더 기다린다(최대 1시간).
     * 다시 잡는 쓰기가 실패하면 던지지 않고 대기 전체를 돌려주며(잠금을 풀지 않는다), 다음에 다시 해 본다.
     *
     * 시도와 같은 모니터를 써서, 시도가 도는 동안은 기다린다.
     */
    @Synchronized
    fun lockRemainingMs(): Long {
        val count = failCount()
        val wait = LockoutPolicy.waitMs(count)
        val nowWall = clock.wallMs()
        val nowElapsed = clock.elapsedMs()
        val lastFailWall = storage.getLong(KEY_LAST_FAIL_WALL)
        val lastFailElapsed = storage.getLong(KEY_LAST_FAIL_ELAPSED)
        val clockUnusable = nowWall < lastFailWall || nowElapsed < lastFailElapsed
        if (wait > 0L && clockUnusable) {
            // 다시 잡았든 못 잡았든 지금은 대기 전체가 남는다.
            rebaseLastFail(nowWall, nowElapsed)
            return wait
        }
        return LockoutPolicy.remainingMs(count, lastFailWall, lastFailElapsed, nowWall, nowElapsed)
    }

    /** 마지막 틀림의 두 시각을 [wall]·[elapsed]로 다시 잡는다(횟수는 그대로). 못 쓰면 그대로 두고 다음에 다시 해 본다. */
    private fun rebaseLastFail(wall: Long, elapsed: Long) {
        try {
            storage.putAll(longs = mapOf(KEY_LAST_FAIL_WALL to wall, KEY_LAST_FAIL_ELAPSED to elapsed))
        } catch (e: IOException) {
            // 위에서 말한 대로 대기 전체를 돌려주고, 다음에 다시 해 본다.
        }
    }

    /** [pin]을 따져 보고, 맞으면 [onPassed]를 한 뒤 [VerifyResult.Ok]를 돌려준다. [onPassed]가 던지면 결과는 나가지 않는다. */
    private fun attemptPin(pin: String, onPassed: () -> Unit): VerifyResult =
        when (val outcome = runAttempt { pinMatches(pin) }) {
            Outcome.Passed -> {
                onPassed()
                VerifyResult.Ok
            }
            is Outcome.Failed -> VerifyResult.Wrong(outcome.attemptsBeforeLock)
            is Outcome.Locked -> VerifyResult.Locked(outcome.waitMs)
        }

    /**
     * 잠겨 있으면 따져 보지도 않고 [Outcome.Locked]를 돌려주고(횟수도 안 센다), 아니면 [isCorrect]로 맞는지 본다.
     * 틀렸으면 횟수를 1 올리고 그때의 두 시계를 적는다. 그 틀림으로 잠기게 되면 [Outcome.Locked]다.
     */
    private fun runAttempt(isCorrect: () -> Boolean): Outcome {
        val remaining = lockRemainingMs()
        if (remaining > 0L) return Outcome.Locked(remaining)
        if (isCorrect()) return Outcome.Passed

        val before = failCount()
        val now = if (before < Int.MAX_VALUE) before + 1 else before
        // 횟수와 그때의 두 시각을 한 번에 쓴다. 못 쓰면 던져서 틀렸다는 결과가 나가지 않는다.
        storage.putAll(
            longs = mapOf(
                KEY_LAST_FAIL_WALL to clock.wallMs(),
                KEY_LAST_FAIL_ELAPSED to clock.elapsedMs(),
                KEY_FAIL_COUNT to now.toLong()
            )
        )

        val wait = LockoutPolicy.waitMs(now)
        return if (wait > 0L) {
            Outcome.Locked(wait)
        } else {
            Outcome.Failed(LockoutPolicy.LOCK_THRESHOLD - now)
        }
    }

    /**
     * 맞는 PIN을 받았으니 틀린 횟수를 0으로 되돌린다. 처음부터 0이면 쓰지 않는다. 못 써도 맞는 PIN이니 열어 준다.
     * 횟수가 남는 쪽이 더 엄격하다.
     */
    private fun resetFailuresIfAny() {
        if (failCount() == 0) return
        try {
            storage.putLong(KEY_FAIL_COUNT, 0L)
        } catch (e: IOException) {
            // 위에서 말한 대로 못 써도 연다.
        }
    }

    // 모양이 틀린 입력은 해시하지 않고 틀린 것으로 본다(저장된 PIN·코드는 늘 규칙에 맞는다). 아주 긴 입력도 여기서 걸러진다.
    private fun pinMatches(pin: String): Boolean =
        PinRules.isValidPin(pin) && matchesStored(KEY_PIN_SALT, KEY_PIN_HASH, pin)

    private fun recoveryMatches(code: String): Boolean {
        val digits = PinRules.normalizeRecovery(code)
        return digits.length == RecoveryCodes.LENGTH &&
            matchesStored(KEY_RECOVERY_SALT, KEY_RECOVERY_HASH, digits)
    }

    private fun matchesStored(saltKey: String, hashKey: String, secret: String): Boolean {
        val salt = decode(storage.getString(saltKey)) ?: return false
        val expected = decode(storage.getString(hashKey)) ?: return false
        return PinHasher.matches(secret, salt, expected)
    }

    private fun protect(secret: String): StoredSecret {
        val salt = PinHasher.newSalt()
        return StoredSecret(
            salt = Base64.getEncoder().encodeToString(salt),
            hash = Base64.getEncoder().encodeToString(PinHasher.hash(secret, salt))
        )
    }

    private fun StoredSecret.asPin(): Map<String, String> =
        mapOf(KEY_PIN_SALT to salt, KEY_PIN_HASH to hash)

    private fun StoredSecret.asRecovery(): Map<String, String> =
        mapOf(KEY_RECOVERY_SALT to salt, KEY_RECOVERY_HASH to hash)

    // 저장소가 깨져 Base64가 아니면 맞는 값이 없는 것으로 본다.
    private fun decode(value: String?): ByteArray? {
        if (value == null) return null
        return try {
            Base64.getDecoder().decode(value)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** 틀린 횟수. 저장된 값이 이상해도 0..Int.MAX_VALUE 안으로 맞춘다. */
    private fun failCount(): Int =
        storage.getLong(KEY_FAIL_COUNT).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    private fun requireValidNewPin(pin: String) {
        require(PinRules.isValidPin(pin)) {
            "새 PIN은 숫자 ${PinRules.MIN_LENGTH}~${PinRules.MAX_LENGTH}자리여야 한다"
        }
    }

    private fun checkPinSet() {
        check(isPinSet()) { "PIN이 아직 없다. 먼저 createPin으로 만든다" }
    }

    private companion object {
        const val KEY_PIN_SALT = "pin_salt"
        const val KEY_PIN_HASH = "pin_hash"
        const val KEY_RECOVERY_SALT = "recovery_salt"
        const val KEY_RECOVERY_HASH = "recovery_hash"
        const val KEY_FAIL_COUNT = "fail_count"
        const val KEY_LAST_FAIL_WALL = "last_fail_wall"
        const val KEY_LAST_FAIL_ELAPSED = "last_fail_elapsed"
    }
}
