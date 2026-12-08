package com.syntaxerror.readingstamp.ui.words

import com.syntaxerror.readingstamp.ui.words.WordTokens.Token
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 문장을 누를 수 있는 단어 토막으로 나누고 단어를 정리하는 규칙(추가 설계 5.4). */
class WordTokensTest {

    @Test
    fun `문장을 단어 토막으로 나눈다`() {
        assertEquals(
            listOf(Token("Hello, ", "hello"), Token("world!", "world")),
            WordTokens.split("Hello, world!")
        )
    }

    @Test
    fun `영어 글자가 없는 토막은 누를 수 없다`() {
        assertEquals(Token("10 ", null), WordTokens.split("It costs 10 dollars.")[2])
    }

    @Test
    fun `앞뒤 문장부호를 떼고 안쪽 아포스트로피는 둔다`() {
        assertEquals("underwater", WordTokens.normalize("\"Underwater!\""))
        assertEquals("it's", WordTokens.normalize("it's"))
        assertEquals("21st", WordTokens.normalize("21st"))
        assertNull(WordTokens.normalize("—"))
    }

    @Test
    fun `인쇄체 아포스트로피는 곧은 아포스트로피로 바꿔 같은 단어로 모은다`() {
        // 신문 글자 인식은 it’s처럼 인쇄체 아포스트로피를 그대로 돌려준다. 단어 찾기에서 친 it's와 같은 단어여야 한다.
        assertEquals("it's", WordTokens.normalize("It’s"))
    }
}
