package com.syntaxerror.readingstamp.ui.words

import android.app.Application
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import androidx.compose.runtime.saveable.SaverScope
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 단어 창 상태를 저장하고 복원하는 저장기([WordSheetState.saver], 1.3.4). 화면이 다시 만들어지는 사이 열린 단어 창이 닫히지 않게
 * 열린 단어와 그 문장만 글자로 남기고, 찾아본 단어 저장소 같은 무거운 것은 저장하지 않고 복원할 때 다시 연결한다.
 * 닫힌 창은 남길 것이 없고, 복원해도 창을 새로 여는 일(찾아본 단어에 남기기)은 하지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
class WordSheetSaverTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val history = WordHistoryRepository(app)
    private val saver = WordSheetState.saver(history)

    // 저장소가 받는 값이라고 늘 답하는 범위. 진짜 저장소의 검사는 아래 번들 시험과 화면 다시 만들기 시험(WordSheetRestoreTest)이 한다.
    private val scope = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    private fun save(state: WordSheetState): Any? = with(saver) { scope.save(state) }

    /**
     * 저장한 값을 안드로이드가 화면을 저장하는 길(Compose의 DisposableSaveableStateRegistry)과 같게 Bundle에 담아 Parcel로 쓰고 읽어
     * 되돌려 받는다. 앱이 뒤에서 죽었다 돌아올 때도 이 길을 지난다.
     */
    @Suppress("UNCHECKED_CAST", "DEPRECATION")
    private fun throughBundle(saved: Any): Any? {
        val bundle = Bundle().apply { putParcelableArrayList("state", arrayListOf(saved) as ArrayList<Parcelable>) }
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            parcel.setDataPosition(0)
            val read = parcel.readBundle(WordSheetSaverTest::class.java.classLoader)!!
            val values: List<Any?> = read.getParcelableArrayList<Parcelable>("state")!!
            return values.single()
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun `열린 단어와 문장을 저장했다 복원하면 같은 단어와 문장으로 열려 있다`() {
        val state = WordSheetState(history).apply { open("spider", "A spider spins a web.") }

        val restored = saver.restore(save(state)!!)

        assertEquals(OpenedWord("spider", "A spider spins a web."), restored?.opened)
    }

    @Test
    fun `문장 없이 연 단어(단어 찾기)는 문장 없이 복원된다`() {
        val state = WordSheetState(history).apply { open("spider") }

        val restored = saver.restore(save(state)!!)

        assertEquals(OpenedWord("spider", null), restored?.opened)
    }

    @Test
    fun `닫은 창은 저장할 것이 없다`() {
        assertNull(save(WordSheetState(history)))
        // 열었다 닫은 창도 같다.
        assertNull(save(WordSheetState(history).apply { open("spider", "A spider spins a web."); dismiss() }))
    }

    @Test
    fun `복원해도 찾아본 단어에 다시 남기지 않는다`() {
        val state = WordSheetState(history).apply { open("spider") }
        val saved = save(state)!!

        saver.restore(saved)
        saver.restore(saved)

        val entry = history.words.value.single()
        assertEquals("spider", entry.word)
        assertEquals(1, entry.count)
    }

    @Test
    fun `복원한 창도 닫을 수 있고, 닫으면 다시 저장할 것이 없다`() {
        val restored = saver.restore(save(WordSheetState(history).apply { open("spider", "A spider spins a web.") })!!)!!

        restored.dismiss()

        assertNull(restored.opened)
        assertNull(save(restored))
    }

    @Test
    fun `저장한 값은 번들과 파슬을 거쳐도 같은 단어와 문장으로 복원된다`() {
        val withSentence = WordSheetState(history).apply { open("spider", "A spider spins a web.") }
        val withoutSentence = WordSheetState(history).apply { open("web") }

        assertEquals(
            OpenedWord("spider", "A spider spins a web."),
            saver.restore(throughBundle(save(withSentence)!!)!!)?.opened
        )
        assertEquals(OpenedWord("web", null), saver.restore(throughBundle(save(withoutSentence)!!)!!)?.opened)
    }

    @Test
    fun `저장한 값은 글자만 담고 저장소 같은 무거운 것은 담지 않는다`() {
        val saved = save(WordSheetState(history).apply { open("spider", "A spider spins a web.") })

        assertTrue(saved is List<*>)
        assertTrue((saved as List<*>).all { it is String })
    }

    @Test
    fun `읽을 수 없는 저장 값은 복원하지 않고 닫힌 창으로 둔다`() {
        val unreadable: List<Any> = listOf(
            emptyList<String>(),
            listOf(1, 2),
            "spider",
            listOf(""),
            listOf("spider", 3),
            listOf("spider", "A spider spins a web.", "extra")
        )

        unreadable.forEach { value -> assertNull("$value", saver.restore(value)) }
    }
}
