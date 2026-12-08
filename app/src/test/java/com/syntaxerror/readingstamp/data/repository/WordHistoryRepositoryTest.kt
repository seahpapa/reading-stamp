package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 찾아본 단어 저장소 시험(Robolectric, 진짜 SharedPreferences, 가짜 시계). 추가 설계 5.5. */
@RunWith(RobolectricTestRunner::class)
class WordHistoryRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** 가짜 시계. 시험이 정한 때를 돌려준다. */
    private var clock = 0L

    private fun newHistory() = WordHistoryRepository(context, now = { clock })

    @Test
    fun `같은 단어는 하나로 합치고 횟수를 늘린다`() {
        val history = newHistory()

        clock = 1_000L
        history.record("cat")
        clock = 2_000L
        history.record("cat")

        assertEquals(listOf(LookedUpWord("cat", 2_000L, 2)), history.words.value)
    }

    @Test
    fun `최근에 찾은 것이 먼저 온다`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")
        clock = 2_000L
        history.record("dog")
        clock = 3_000L
        history.record("bird")
        assertEquals(listOf("bird", "dog", "cat"), history.words.value.map { it.word })

        // 다시 찾은 단어는 맨 앞으로 온다.
        clock = 4_000L
        history.record("cat")

        assertEquals(
            listOf(LookedUpWord("cat", 4_000L, 2), LookedUpWord("bird", 3_000L, 1), LookedUpWord("dog", 2_000L, 1)),
            history.words.value
        )
    }

    @Test
    fun `300개를 넘으면 가장 오래된 것부터 버린다`() {
        val history = newHistory()

        for (i in 0..WordHistoryRepository.MAX) {
            clock = 1_000L * (i + 1)
            history.record("word$i")
        }

        val words = history.words.value
        assertEquals(WordHistoryRepository.MAX, words.size)
        assertFalse(words.any { it.word == "word0" })
        assertEquals("word${WordHistoryRepository.MAX}", words.first().word)
        assertEquals("word1", words.last().word)
    }

    @Test
    fun `하나 지우기와 모두 지우기`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")
        clock = 2_000L
        history.record("dog")

        history.remove("cat")

        assertEquals(listOf(LookedUpWord("dog", 2_000L, 1)), history.words.value)
        assertEquals(listOf(LookedUpWord("dog", 2_000L, 1)), newHistory().words.value)

        history.clear()

        assertEquals(emptyList<LookedUpWord>(), history.words.value)
        assertEquals(emptyList<LookedUpWord>(), newHistory().words.value)
    }

    @Test
    fun `저장소를 새로 만들어도 남아 있다`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")
        clock = 2_000L
        history.record("dog")
        clock = 3_000L
        history.record("cat")

        val reopened = newHistory()

        assertEquals(
            listOf(LookedUpWord("cat", 3_000L, 2), LookedUpWord("dog", 2_000L, 1)),
            reopened.words.value
        )
        // 다시 연 저장소에서 찾아도 횟수가 이어진다.
        clock = 4_000L
        reopened.record("dog")
        assertEquals(LookedUpWord("dog", 4_000L, 2), reopened.words.value.first())
    }

    @Test
    fun `저장된 글이 깨져 있으면 빈 목록으로 시작하고 계속 쓸 수 있다`() {
        context.getSharedPreferences(WordHistoryRepository.PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(WordHistoryRepository.KEY_WORDS, "{깨진 글")
            .commit()

        val history = newHistory()
        assertEquals(emptyList<LookedUpWord>(), history.words.value)

        clock = 1_000L
        history.record("cat")
        assertEquals(listOf(LookedUpWord("cat", 1_000L, 1)), newHistory().words.value)
    }
}
