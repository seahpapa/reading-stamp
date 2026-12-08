package com.syntaxerror.readingstamp.data.model

import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 같은 책을 찾는 열쇠(제목 정리) 시험. 순수 JVM. */
class TitleKeyTest {

    @Test
    fun `대소문자·띄어쓰기·문장부호를 무시한다`() {
        assertEquals("thelittlefox", TitleKey.normalize("The Little Fox"))
        assertEquals("thelittlefox", TitleKey.normalize("the  little fox"))
        assertEquals("thelittlefox", TitleKey.normalize("THE LITTLE FOX!"))
        assertEquals(TitleKey.normalize("곰 세 마리"), TitleKey.normalize("곰세마리"))
        assertEquals("", TitleKey.normalize(""))
    }

    @Test
    fun `전각 글자와 풀어 쓴 한글은 같게, 숫자는 다르게 본다`() {
        // 전각 영문·전각 공백·전각 느낌표
        assertEquals("thelittlefox", TitleKey.normalize("ＴＨＥ　ＬＩＴＴＬＥ　ＦＯＸ！"))

        // 자모로 풀어 쓴 한글(NFD)도 글자로 합쳐 쓴 한글과 같다.
        val composed = "곰세마리"
        val decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD)
        assertNotEquals(composed, decomposed)
        assertEquals(TitleKey.normalize(composed), TitleKey.normalize(decomposed))

        // 숫자는 남긴다: 시리즈의 다른 권은 다른 책이다.
        assertNotEquals(TitleKey.normalize("Magic Tree House 5"), TitleKey.normalize("Magic Tree House 6"))
    }
}
