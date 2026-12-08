package com.syntaxerror.readingstamp.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 번역에 쓰는 글 다듬기: 단어 정리, 문장 나누기·자르기, 화면에 보일 안내 글. */
class TranslationTextsTest {

    @Test
    fun `앞뒤 따옴표와 문장부호를 떼고 글자의 대소문자는 그대로 둔다`() {
        // 소문자로 바꾸지 않는다: 번역기가 고유명사(Paris)와 보통 단어를 구분하게.
        assertEquals("Penguins", TranslationTexts.cleanWord("“Penguins,”"))
        assertEquals("Paris", TranslationTexts.cleanWord("\"Paris!\""))
    }

    @Test
    fun `안쪽 아포스트로피는 둔다`() {
        assertEquals("don't", TranslationTexts.cleanWord("don't"))
    }

    @Test
    fun `인쇄체 아포스트로피는 곧은 아포스트로피로 바꿔 같은 글로 모은다`() {
        // 신문 글자 인식은 It’s처럼 인쇄체를 돌려준다. 단어 찾기에서 친 It's와 같아야 캐시가 같은 글로 본다.
        assertEquals("It's", TranslationTexts.cleanWord("It’s"))
    }

    @Test
    fun `앞뒤 빈칸과 점을 떼고 안쪽 붙임표는 둔다`() {
        assertEquals("well-known", TranslationTexts.cleanWord("  well-known. "))
    }

    @Test
    fun `숫자와 기호뿐이면 빈 문자열이다`() {
        for (raw in listOf("", "   ", "123", "3.5", "...", "—", "“”", "10%")) {
            assertEquals("[$raw]", "", TranslationTexts.cleanWord(raw))
        }
    }

    @Test
    fun `영어 글자가 없는 한글은 빈 문자열이다`() {
        // 영어에서 한국어로만 번역한다. 누를 수 있는 단어를 정하는 WordTokens.normalize와 같은 기준이다.
        assertEquals("", TranslationTexts.cleanWord("펭귄"))
    }

    @Test
    fun `문장 끝 다음 빈칸에서 나누고 소수점 안은 나누지 않는다`() {
        assertEquals(
            listOf("Hi there.", "It is 3.5 km!", "Is it?", "Yes."),
            TranslationTexts.splitSentences("Hi there. It is 3.5 km! Is it? Yes.")
        )
    }

    @Test
    fun `점 뒤에 빈칸이 없으면 나누지 않는다`() {
        assertEquals(listOf("U.S.A is big."), TranslationTexts.splitSentences("U.S.A is big."))
    }

    @Test
    fun `닫는 따옴표와 괄호는 그 문장에 붙여 나눈다`() {
        assertEquals(
            listOf("He said, \"Go.\"", "Then left."),
            TranslationTexts.splitSentences("He said, \"Go.\" Then left.")
        )
        assertEquals(
            listOf("He said, “Go.”", "Then left."),
            TranslationTexts.splitSentences("He said, “Go.” Then left.")
        )
        assertEquals(listOf("(Really?)", "Yes."), TranslationTexts.splitSentences("(Really?) Yes."))
    }

    @Test
    fun `줄바꿈과 겹친 빈칸도 문장 사이로 본다`() {
        assertEquals(
            listOf("One.", "Two!", "Three?"),
            TranslationTexts.splitSentences("One.\n\nTwo!   Three?")
        )
    }

    @Test
    fun `빈 글이나 빈칸뿐인 글은 문장이 없다`() {
        assertEquals(emptyList<String>(), TranslationTexts.splitSentences(""))
        assertEquals(emptyList<String>(), TranslationTexts.splitSentences("  \n "))
    }

    @Test
    fun `문장 끝이 없는 글은 한 문장이다`() {
        assertEquals(listOf("Penguins Are Cool"), TranslationTexts.splitSentences("  Penguins Are Cool "))
    }

    @Test
    fun `한 번에 번역하는 문장은 1000자까지다`() {
        assertEquals(1000, TranslationTexts.MAX_SENTENCE_CHARS)
    }

    @Test
    fun `한도 안의 글은 앞뒤 빈칸만 떼고 그대로 둔다`() {
        assertEquals("I like cats.", TranslationTexts.clip("  I like cats.  "))
        val exact = "a".repeat(TranslationTexts.MAX_SENTENCE_CHARS)
        assertEquals(exact, TranslationTexts.clip(exact))
    }

    @Test
    fun `한도를 넘으면 한도 안의 마지막 문장 끝까지만 남긴다`() {
        // 문장 하나가 28자라서 빈칸까지 29자씩. 34문장(985자)까지 한도 안이고, 35문장째는 넘는다.
        val text = "This is sentence number one. ".repeat(100)

        val clipped = TranslationTexts.clip(text)

        assertEquals("This is sentence number one. ".repeat(34).trimEnd(), clipped)
        assertTrue("${clipped.length}자", clipped.length <= TranslationTexts.MAX_SENTENCE_CHARS)
    }

    @Test
    fun `한도를 넘는 한 문장은 글자 수로 자른다`() {
        // 문장 끝이 맨 뒤에만 있는 2100자 한 문장.
        val text = "abcdef ".repeat(300).trimEnd() + "."

        assertEquals(text.take(TranslationTexts.MAX_SENTENCE_CHARS), TranslationTexts.clip(text))
    }

    @Test
    fun `상태별 안내 글`() {
        assertEquals(
            "한국어 번역 데이터를 받고 있어요 (약 40MB, 한 번만)",
            TranslationTexts.message(ModelState.Downloading)
        )
        assertEquals(
            "인터넷에 연결되면 번역 데이터를 한 번 받아요",
            TranslationTexts.message(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED))
        )
        assertEquals(
            "번역 데이터를 받지 못했어요",
            TranslationTexts.message(ModelState.Failed(Failure.OTHER))
        )
        assertEquals("이 기기에서는 번역을 쓸 수 없어요", TranslationTexts.message(ModelState.Unavailable))
    }

    @Test
    fun `나머지 상태에는 안내 글이 없다`() {
        for (state in listOf(ModelState.Unknown, ModelState.Checking, ModelState.Missing, ModelState.Ready)) {
            assertNull(state.toString(), TranslationTexts.message(state))
        }
    }
}
