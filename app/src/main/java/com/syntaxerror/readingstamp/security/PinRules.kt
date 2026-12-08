package com.syntaxerror.readingstamp.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * 부모 PIN 규칙.
 *
 * 숫자는 ASCII 0~9만 센다. `Char.isDigit()`은 전각 숫자(１２３４)나 아랍 인도 숫자도 숫자로 쳐서,
 * 눈으로 같아 보여도 해시가 다른 PIN이 만들어진다.
 */
object PinRules {

    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 6

    /** PIN은 숫자 [MIN_LENGTH]~[MAX_LENGTH]자리다. */
    fun isValidPin(pin: String): Boolean =
        pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it.isAsciiDigit() }

    /** 4자리씩 띄어 보인 복구 코드("1234 5678")나 하이픈이 든 입력에서 숫자만 남긴다. */
    fun normalizeRecovery(input: String): String = input.filter { it.isAsciiDigit() }

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
}

/**
 * PIN·복구 코드 해시. PBKDF2-HMAC-SHA256, 256비트.
 *
 * 저장해 둔 해시를 업데이트 뒤에도 다시 만들 수 있어야 해서 알고리즘·길이·[ITERATIONS]는 함부로 바꾸지 않는다
 * (PinRulesTest가 값으로 못 박아 둔다).
 */
object PinHasher {

    const val ITERATIONS = 50_000

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256

    private val random = SecureRandom()

    /** 새 소금 16바이트. */
    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { random.nextBytes(it) }

    fun hash(secret: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val chars = secret.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    /** [secret]을 [salt]로 해시한 값이 [expected]와 같은가. 걸리는 시간이 맞은 자리 수에 달라지지 않게 비교한다. */
    fun matches(secret: String, salt: ByteArray, expected: ByteArray): Boolean =
        MessageDigest.isEqual(hash(secret, salt), expected)
}

/** 복구 코드. 만들 때 한 번만 보여 주고, 저장소에는 해시만 남는다. */
object RecoveryCodes {

    const val LENGTH = 8

    private const val GROUP = 4

    /** 숫자 [LENGTH]자리. 한 자리씩 뽑아 이어 붙여서 0으로 시작해도 자리 수가 줄지 않는다. */
    fun generate(random: SecureRandom = SecureRandom()): String =
        buildString(LENGTH) {
            repeat(LENGTH) { append(random.nextInt(10)) }
        }

    /** 눈으로 옮겨 적기 쉽게 4자리씩 띄운다("12345678" → "1234 5678"). */
    fun format(code: String): String = code.chunked(GROUP).joinToString(" ")
}
