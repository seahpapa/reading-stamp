package com.syntaxerror.readingstamp.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [KoreanSnackbarHost]: 단추 없는 알림 글은 글 상자([Text])로 그리고(낱말 안에서 줄이 바뀌지 않게), 누르는 단추나 닫기 단추가 있는
 * 스낵바는 머티리얼 기본 스낵바로 그려 단추를 빠뜨리지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
class KoreanSnackbarHostTest {

    @get:Rule
    val compose = createComposeRule()

    private val joiner = KoreanWords.JOINER

    /** 글 상자가 실제로 그린 글(접착 문자가 든 글일 수 있다). 찾는 글(semantics)과 달리 그리는 글이다. */
    private fun drawn(text: String): String {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.first().layoutInput.text.text
    }

    @Test
    fun `단추 없는 스낵바는 글 상자로 그리고 누를 곳이 없다`() {
        val host = SnackbarHostState()
        compose.setContent {
            KoreanSnackbarHost(host)
            LaunchedEffect(Unit) { host.showSnackbar("사진을 저장하지 못했어요.") }
        }
        compose.waitForIdle()

        compose.onNodeWithText("사진을 저장하지 못했어요.").assertIsDisplayed()
        assertEquals("사${joiner}진${joiner}을 저${joiner}장${joiner}하${joiner}지 못${joiner}했${joiner}어${joiner}요.", drawn("사진을 저장하지 못했어요."))
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun `누르는 단추가 있는 스낵바는 머티리얼 기본 스낵바로 그려 단추를 빠뜨리지 않는다`() {
        val host = SnackbarHostState()
        var result: SnackbarResult? = null
        compose.setContent {
            KoreanSnackbarHost(host)
            LaunchedEffect(Unit) { result = host.showSnackbar("기록을 지웠어요.", actionLabel = "되돌리기") }
        }
        compose.waitForIdle()

        compose.onNodeWithText("기록을 지웠어요.").assertIsDisplayed()
        // 머티리얼 기본 스낵바는 글을 그대로 그린다(접착 문자 없음).
        assertEquals("기록을 지웠어요.", drawn("기록을 지웠어요."))
        compose.onNodeWithText("되돌리기").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, result) }
    }

    @Test
    fun `닫기 단추가 있는 스낵바도 머티리얼 기본 스낵바로 그려 단추를 빠뜨리지 않는다`() {
        val host = SnackbarHostState()
        var result: SnackbarResult? = null
        compose.setContent {
            KoreanSnackbarHost(host)
            LaunchedEffect(Unit) {
                result = host.showSnackbar("저장했어요.", withDismissAction = true, duration = SnackbarDuration.Indefinite)
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("저장했어요.").assertIsDisplayed()
        assertEquals("저장했어요.", drawn("저장했어요."))
        // 누를 곳은 닫기 단추 하나뿐이다.
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onAllNodes(hasClickAction())[0].performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(SnackbarResult.Dismissed, result) }
    }
}
