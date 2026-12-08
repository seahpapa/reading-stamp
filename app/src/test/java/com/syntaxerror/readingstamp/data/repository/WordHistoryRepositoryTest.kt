package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    // ---- 뜻(1.3.2): 찾아본 단어에 뜻을 남긴다 ----

    /** [json]을 prefs에 그대로 둔다. 1.3.1이 남긴 파일처럼 새 앱이 쓰지 않은 모양을 만들 때 쓴다. */
    private fun storeRaw(json: String) {
        context.getSharedPreferences(WordHistoryRepository.PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(WordHistoryRepository.KEY_WORDS, json)
            .commit()
    }

    @Test
    fun `뜻 칸이 없는 옛 JSON(1_3_1)을 그대로 읽는다`() {
        // 1.3.1이 남긴 모양: word, lastAt, count 셋뿐이고 뜻 칸이 없다.
        storeRaw("""[{"word":"penguin","lastAt":1,"count":2}]""")

        val history = newHistory()

        assertEquals(listOf(LookedUpWord("penguin", 1L, 2)), history.words.value)
        assertNull(history.words.value.single().meaning)
        // 옛 목록 위에 계속 쓸 수 있다.
        history.setMeaning("penguin", "펭귄")
        assertEquals("펭귄", newHistory().words.value.single().meaning)
    }

    @Test
    fun `뜻을 붙이면 순서·횟수·찾은 때는 그대로다`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")
        clock = 2_000L
        history.record("dog")
        clock = 3_000L
        history.record("cat")
        // 뜻을 붙이는 때는 단어를 찾은 때가 아니다.
        clock = 9_000L

        history.setMeaning("dog", "개")

        assertEquals(
            listOf(LookedUpWord("cat", 3_000L, 2), LookedUpWord("dog", 2_000L, 1, "개")),
            history.words.value
        )
    }

    @Test
    fun `목록에 없는 단어에는 뜻을 붙이지 않는다`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")

        history.setMeaning("dog", "개")

        assertEquals(listOf(LookedUpWord("cat", 1_000L, 1)), history.words.value)
        // 저장된 것도 그대로다(없는 단어가 슬쩍 남지 않는다).
        assertEquals(listOf(LookedUpWord("cat", 1_000L, 1)), newHistory().words.value)
    }

    @Test
    fun `같은 단어를 다시 찾으면 뜻이 남는다`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")
        history.setMeaning("cat", "고양이")

        clock = 2_000L
        history.record("cat")

        assertEquals(listOf(LookedUpWord("cat", 2_000L, 2, "고양이")), history.words.value)
        assertEquals(listOf(LookedUpWord("cat", 2_000L, 2, "고양이")), newHistory().words.value)
    }

    @Test
    fun `300개 한도와 최근 순서는 뜻이 있어도 같다`() {
        val history = newHistory()

        for (i in 0..WordHistoryRepository.MAX) {
            clock = 1_000L * (i + 1)
            history.record("word$i")
            history.setMeaning("word$i", "뜻$i")
        }

        val max = WordHistoryRepository.MAX
        val words = history.words.value
        assertEquals(max, words.size)
        assertFalse(words.any { it.word == "word0" })
        assertEquals(LookedUpWord("word$max", 1_000L * (max + 1), 1, "뜻$max"), words.first())
        assertEquals(LookedUpWord("word1", 2_000L, 1, "뜻1"), words.last())

        // 맨 끝 단어의 뜻을 바꿔도 목록의 자리는 그대로다(맨 앞으로 오지 않는다).
        history.setMeaning("word1", "새 뜻")
        assertEquals(LookedUpWord("word1", 2_000L, 1, "새 뜻"), history.words.value.last())
        assertEquals("word$max", history.words.value.first().word)
    }

    @Test
    fun `뜻이 있는 목록을 새 저장소로 다시 읽어도 뜻이 남는다`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")
        history.setMeaning("cat", "고양이")
        clock = 2_000L
        history.record("dog")

        val reopened = newHistory()

        assertEquals(
            listOf(LookedUpWord("dog", 2_000L, 1), LookedUpWord("cat", 1_000L, 1, "고양이")),
            reopened.words.value
        )
        // 다시 연 저장소에서 찾아도 뜻이 이어진다.
        clock = 3_000L
        reopened.record("cat")
        assertEquals(LookedUpWord("cat", 3_000L, 2, "고양이"), reopened.words.value.first())
    }

    @Test
    fun `빈 뜻은 붙이지 않는다`() {
        val history = newHistory()
        clock = 1_000L
        history.record("cat")
        history.setMeaning("cat", "고양이")

        history.setMeaning("cat", "  ")

        assertEquals(listOf(LookedUpWord("cat", 1_000L, 1, "고양이")), history.words.value)
    }
}
