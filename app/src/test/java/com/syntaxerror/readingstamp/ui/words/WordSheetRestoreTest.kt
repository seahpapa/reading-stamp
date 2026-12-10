package com.syntaxerror.readingstamp.ui.words

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 열린 단어 창은 화면이 다시 만들어져도(회전, 글자 크기·창 크기 변경) 같은 단어로 다시 열려 있고, 닫은 창은 되살아나지
 * 않는다(1.3.4). 화면을 저장했다 다시 만드는 일은 [StateRestorationTester]가 흉내 낸다. 액티비티를 진짜로 다시 만드는 시험은
 * [ActivityRecreateWindowsTest], 진짜 회전은 에뮬레이터에서 본다.
 */
@RunWith(RobolectricTestRunner::class)
class WordSheetRestoreTest {

    @get:Rule
    val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val history = WordHistoryRepository(app)
    private val translator = readyTranslator()

    // 화면이 지금 쥐고 있는 단어 창 상태. 화면이 다시 만들어지면 새 것으로 바뀐다.
    private var sheet: WordSheetState? = null

    /** 상태만: 화면들이 쓰는 그대로 상태 홀더를 만든다. */
    @Composable
    private fun StateOnly() {
        sheet = rememberWordSheetState(history)
    }

    /** 창까지: 상태 홀더와 그 창(아래에서 올라오는 시트)을 함께 그린다. */
    @Composable
    private fun WithWindow() {
        val state = rememberWordSheetState(history)
        sheet = state
        WordSheet(state = state, translator = translator, onSpeak = {})
    }

    private fun opened(): OpenedWord? = compose.runOnIdle { sheet!!.opened }

    /** 창 바깥의 어두운 곳을 눌러 닫는다. 시트 바깥 막이 내놓는 누르기 동작을 부른다(손가락 좌표는 시트 크기에 따라 시트 위가 될 수 있다). */
    private fun tapOutsideWindow() {
        compose.onNode(hasContentDescription("Close sheet")).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** 창을 아래로 내려 닫는다. 시트 위쪽 손잡이가 내놓는 닫기 동작(내리기와 같은 길, 화면 읽기 도구가 쓰는 동작)을 부른다. */
    private fun swipeWindowDown() {
        compose.onNode(hasContentDescription("Drag handle")).performSemanticsAction(SemanticsActions.Dismiss)
        compose.waitForIdle()
    }

    // ---- 상태 홀더 ----

    @Test
    fun `열린 단어 창은 화면이 다시 만들어져도 같은 단어와 문장으로 열려 있다`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { StateOnly() }
        compose.runOnIdle { sheet!!.open("spider", "A spider spins a web.") }

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(OpenedWord("spider", "A spider spins a web."), opened())
    }

    @Test
    fun `문장 없이 연 단어 창도(단어 찾기) 같은 단어로 열려 있다`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { StateOnly() }
        compose.runOnIdle { sheet!!.open("spider") }

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(OpenedWord("spider", null), opened())
    }

    @Test
    fun `단어를 바꿔 열었으면 마지막으로 연 단어가 다시 열린다`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { StateOnly() }
        compose.runOnIdle {
            sheet!!.open("spider", "A spider spins a web.")
            sheet!!.open("web")
        }

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(OpenedWord("web", null), opened())
    }

    @Test
    fun `닫은 단어 창은 화면이 다시 만들어져도 닫힌 채다`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { StateOnly() }
        compose.runOnIdle {
            sheet!!.open("spider", "A spider spins a web.")
            sheet!!.dismiss()
        }

        restoration.emulateSavedInstanceStateRestore()

        assertNull(opened())
    }

    @Test
    fun `다시 만들어진 화면에서 창을 닫으면 한 번 더 다시 만들어져도 되살아나지 않는다`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { StateOnly() }
        compose.runOnIdle { sheet!!.open("spider", "A spider spins a web.") }
        restoration.emulateSavedInstanceStateRestore()
        assertNotNull(opened())

        compose.runOnIdle { sheet!!.dismiss() }
        restoration.emulateSavedInstanceStateRestore()

        assertNull(opened())
    }

    @Test
    fun `화면이 다시 만들어져도 찾아본 단어에 한 번 더 남기지 않는다`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { StateOnly() }
        compose.runOnIdle { sheet!!.open("spider", "A spider spins a web.") }

        restoration.emulateSavedInstanceStateRestore()
        restoration.emulateSavedInstanceStateRestore()

        val entry = history.words.value.single()
        assertEquals("spider", entry.word)
        assertEquals(1, entry.count)
    }

    // ---- 창(시트) ----

    @Test
    fun `열린 단어 창은 화면이 다시 만들어진 뒤에도 같은 단어와 뜻과 문장 번역 단추로 보인다`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { WithWindow() }
        compose.runOnIdle { sheet!!.open("spider", "A spider spins a web.") }
        compose.onNodeWithText("spider").assertIsDisplayed()
        compose.onNodeWithText("거미").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("spider").assertIsDisplayed()
        // 뜻은 새로 불러온다(번역 캐시가 있으면 바로 나온다).
        compose.onNodeWithText("거미").assertIsDisplayed()
        compose.onNodeWithText("이 문장 번역 보기").assertIsDisplayed()
    }

    @Test
    fun `창 바깥을 눌러 닫으면 화면이 다시 만들어져도 창이 보이지 않는다`() {
        assertClosedWindowStaysClosed(::tapOutsideWindow)
    }

    @Test
    fun `창을 아래로 내려 닫으면 화면이 다시 만들어져도 창이 보이지 않는다`() {
        assertClosedWindowStaysClosed(::swipeWindowDown)
    }

    /** 창을 열어 [close]로 닫고 나면 창이 닫히고, 화면이 다시 만들어져도 되살아나지 않는다. */
    private fun assertClosedWindowStaysClosed(close: () -> Unit) {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { WithWindow() }
        compose.runOnIdle { sheet!!.open("spider", "A spider spins a web.") }
        compose.onNodeWithText("spider").assertIsDisplayed()

        close()
        assertNull(opened())
        compose.onNodeWithText("spider").assertDoesNotExist()

        restoration.emulateSavedInstanceStateRestore()

        assertNull(opened())
        compose.onNodeWithText("spider").assertDoesNotExist()
    }
}
