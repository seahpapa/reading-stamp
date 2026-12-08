package com.syntaxerror.readingstamp.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 부모 PIN·복구 코드 규칙과 해시 시험. Android 없이 JVM에서 돈다. */
class PinRulesTest {

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun `PIN은 숫자 4~6자리만 된다`() {
        assertTrue(PinRules.isValidPin("1234"))
        assertTrue(PinRules.isValidPin("12345"))
        assertTrue(PinRules.isValidPin("123456"))
        // 0으로 시작해도 PIN이다.
        assertTrue(PinRules.isValidPin("0000"))
        assertTrue(PinRules.isValidPin("000000"))

        assertFalse(PinRules.isValidPin("123"))
        assertFalse(PinRules.isValidPin("1234567"))
        assertFalse(PinRules.isValidPin("12a4"))
        assertFalse(PinRules.isValidPin(""))
        assertFalse(PinRules.isValidPin("12 34"))
        assertFalse(PinRules.isValidPin("-123"))
        assertFalse(PinRules.isValidPin("12.4"))
    }

    @Test
    fun `전각이나 다른 나라 숫자는 PIN이 아니다`() {
        // Char.isDigit()은 이런 글자도 숫자로 치지만, 해시가 달라져서 같은 PIN으로 읽히지 않는다.
        assertFalse(PinRules.isValidPin("１２３４")) // 전각 1234
        assertFalse(PinRules.isValidPin("١٢٣٤")) // 아랍 인도 숫자 1234
    }

    @Test
    fun `복구 코드는 숫자 8자리이고 4자리씩 띄어 보인다`() {
        val code = RecoveryCodes.generate()
        assertEquals(8, code.length)
        assertTrue("숫자 8자리여야 한다", code.all { it in '0'..'9' })

        assertEquals("1234 5678", RecoveryCodes.format("12345678"))
        // 앞자리 0도 그대로 보인다.
        assertEquals("0012 3456", RecoveryCodes.format("00123456"))
        // 만든 코드를 보이면 4자리, 띄어쓰기, 4자리다.
        assertTrue(RecoveryCodes.format(code).matches(Regex("""\d{4} \d{4}""")))
    }

    @Test
    fun `복구 코드는 0으로 시작해도 8자리를 지키고 매번 다르다`() {
        val codes = List(2_000) { RecoveryCodes.generate() }
        assertTrue(codes.all { it.length == 8 && it.all { c -> c in '0'..'9' } })
        // 0으로 시작하는 코드가 나왔는데도 8자리면 앞자리 0을 자르지 않는다는 뜻이다(안 나올 확률은 10의 -91제곱쯤).
        assertTrue(codes.any { it.startsWith("0") })
        // 상수만 돌려주는 생성기를 걸러 낸다.
        assertTrue(codes.toSet().size > 1_000)
    }

    @Test
    fun `보이는 모양의 복구 코드에서 숫자만 다시 뽑는다`() {
        val code = RecoveryCodes.generate()
        assertEquals(code, PinRules.normalizeRecovery(RecoveryCodes.format(code)))
        assertEquals("12345678", PinRules.normalizeRecovery("1234 5678"))
        assertEquals("12345678", PinRules.normalizeRecovery(" 1234-5678 \n"))
        assertEquals("", PinRules.normalizeRecovery("abcd"))
    }

    @Test
    fun `같은 PIN과 소금은 같은 해시, 다른 PIN은 다른 해시`() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("1234", salt)

        assertEquals("256비트", 32, hash.size)
        assertArrayEquals(hash, PinHasher.hash("1234", salt))
        assertFalse(hash.contentEquals(PinHasher.hash("1235", salt)))

        assertTrue(PinHasher.matches("1234", salt, hash))
        assertFalse(PinHasher.matches("1235", salt, hash))
        // 길이가 다른 값과도 안전하게 틀린 것으로 본다.
        assertFalse(PinHasher.matches("1234", salt, ByteArray(0)))
    }

    @Test
    fun `소금은 16바이트이고 만들 때마다 달라 같은 PIN도 해시가 다르다`() {
        val first = PinHasher.newSalt()
        val second = PinHasher.newSalt()

        assertEquals(16, first.size)
        assertEquals(16, second.size)
        assertFalse("소금이 두 번 같게 나왔다", first.contentEquals(second))
        assertFalse(PinHasher.hash("1234", first).contentEquals(PinHasher.hash("1234", second)))
    }

    @Test
    fun `해시는 PBKDF2-HMAC-SHA256 256비트로 고정이다`() {
        // 저장해 둔 해시를 업데이트 뒤에도 같은 값으로 다시 만들 수 있어야 해서, 알고리즘과 횟수를 값으로 못 박아 둔다.
        assertEquals(50_000, PinHasher.ITERATIONS)

        // RFC 7914 11장의 값(앞 32바이트). 파이썬 hashlib으로도 같은 값이 나온다.
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc",
            PinHasher.hash("passwd", "salt".toByteArray(), iterations = 1).toHex()
        )
        // 앱이 쓰는 값(50_000번)으로 한 번 더: PIN 1234, 소금은 0~15 바이트.
        val salt = ByteArray(16) { it.toByte() }
        assertEquals(
            "8338397ff7a63667dbf1507b64bf5991b53c20e0e2c3e3da4b041f835d687438",
            PinHasher.hash("1234", salt).toHex()
        )
    }
}
