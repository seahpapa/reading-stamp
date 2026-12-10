package com.syntaxerror.readingstamp.ui.components

import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 화면의 [Text]: 보이는 글에는 낱말 접착 문자가 들어가지만, 시험과 접근성이 읽는 글(semantics)은 넘겨 준 글 그대로다.
 * 머티리얼 글 상자는 제 안쪽에 보이는 글을 semantics 글로 달기 때문에, 바깥에서 넘겨 준 글이 그것을 이기는지를 여기서 못 박는다.
 * 이게 깨지면 글로 화면을 찾는 다른 시험(아래 탭, 단어 창, 방침 줄 등)이 모두 깨진다.
 */
@RunWith(RobolectricTestRunner::class)
class KoreanTextTest {

    @get:Rule
    val compose = createComposeRule()

    private val joiner = KoreanWords.JOINER

    @Test
    fun `한글 글은 보이는 글에만 접착 문자가 있고 찾는 글은 넘겨 준 그대로다`() {
        var layout: TextLayoutResult? = null
        compose.setContent { Text("발음 듣기", onTextLayout = { layout = it }) }
        compose.waitForIdle()

        // 그리는 글: 낱말 안쪽에 접착 문자.
        assertEquals("발${joiner}음 듣${joiner}기", layout!!.layoutInput.text.text)
        // 찾는 글(semantics): 넘겨 준 글. 머티리얼이 단 접착 문자 든 글이 이기면 첫 줄이 실패한다.
        compose.onNodeWithText("발음 듣기").assertIsDisplayed()
        compose.onNodeWithText("발${joiner}음 듣${joiner}기").assertDoesNotExist()
    }

    @Test
    fun `접근성이 읽는 글 목록은 넘겨 준 글 하나뿐이다`() {
        compose.setContent { Text("발음 듣기") }
        compose.waitForIdle()

        // 머티리얼 글 상자 안쪽에서 단 접착 문자 든 글이 같이 남아 있으면 목록이 둘이 된다.
        val texts = compose.onNodeWithText("발음 듣기", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text]
        assertEquals(listOf("발음 듣기"), texts.map { it.text })
    }

    @Test
    fun `단추 안의 글도 넘겨 준 글로 찾고 누를 수 있다`() {
        var clicks = 0
        compose.setContent { Button(onClick = { clicks++ }) { Text("지우기") } }

        compose.onNodeWithText("지우기").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
        compose.onNodeWithText("지${joiner}우${joiner}기").assertDoesNotExist()
    }

    @Test
    fun `줄 수 제한은 그대로 따른다`() {
        var layout: TextLayoutResult? = null
        compose.setContent {
            Text(
                "사진을 등록하면 영어 본문을 원어민 발음으로 들려줘요",
                maxLines = 1,
                onTextLayout = { layout = it }
            )
        }
        compose.waitForIdle()

        // Robolectric(LEGACY 그래픽)은 글을 줄로 나누지 않아 lineCount가 늘 1이다. 줄 수 제한이 빠져도 같으므로, 글 상자가 받아 간 줄 수 제한 값을 본다.
        assertEquals(1, layout!!.layoutInput.maxLines)
        compose.onNodeWithText("사진을 등록하면 영어 본문을 원어민 발음으로 들려줘요").assertExists()
    }

    @Test
    fun `줄바꿈 설정이 따로 없으면 줄 길이를 고르게 나누는 설정을 쓴다`() {
        var layout: TextLayoutResult? = null
        compose.setContent { Text("사진을 등록하면 영어 본문을 원어민 발음으로 들려줘요", onTextLayout = { layout = it }) }
        compose.waitForIdle()

        assertEquals(LineBreak.Strategy.Balanced, layout!!.layoutInput.style.lineBreak.strategy)
    }

    @Test
    fun `부른 쪽이 정한 줄바꿈 설정은 바꾸지 않는다`() {
        var layout: TextLayoutResult? = null
        compose.setContent {
            Text(
                "사진을 등록하면 영어 본문을 원어민 발음으로 들려줘요",
                style = TextStyle(lineBreak = LineBreak.Heading),
                onTextLayout = { layout = it }
            )
        }
        compose.waitForIdle()

        assertEquals(LineBreak.Heading, layout!!.layoutInput.style.lineBreak)
    }

    @Test
    fun `한글이 없는 글은 그대로 그린다`() {
        var layout: TextLayoutResult? = null
        compose.setContent { Text("Kids Times 12/08", onTextLayout = { layout = it }) }
        compose.waitForIdle()

        assertEquals("Kids Times 12/08", layout!!.layoutInput.text.text)
        compose.onNodeWithText("Kids Times 12/08").assertIsDisplayed()
    }

    @Test
    fun `꾸민 글은 건드리지 않는다`() {
        var layout: TextLayoutResult? = null
        compose.setContent { Text(AnnotatedString("정보를 보내요"), onTextLayout = { layout = it }) }
        compose.waitForIdle()

        assertEquals("정보를 보내요", layout!!.layoutInput.text.text)
        compose.onNodeWithText("정보를 보내요").assertIsDisplayed()
    }

    @Test
    fun `글이 바뀌면 바뀐 글에 맞게 다시 그린다`() {
        var shown by mutableStateOf("오늘 첫 리딩을")
        var layout: TextLayoutResult? = null
        compose.setContent { Text(shown, onTextLayout = { layout = it }) }
        compose.waitForIdle()
        assertEquals("오${joiner}늘 첫 리${joiner}딩${joiner}을", layout!!.layoutInput.text.text)

        shown = "Hello"
        compose.waitForIdle()
        assertEquals("Hello", layout!!.layoutInput.text.text)
        compose.onNodeWithText("Hello").assertIsDisplayed()
        compose.onNodeWithText("오늘 첫 리딩을").assertDoesNotExist()
    }

    @Test
    fun `스낵바 글도 넘겨 준 글로 찾는다`() {
        val host = SnackbarHostState()
        compose.setContent {
            KoreanSnackbarHost(host)
            LaunchedEffect(Unit) { host.showSnackbar("사진을 저장하지 못했어요.") }
        }
        compose.waitForIdle()

        compose.onNodeWithText("사진을 저장하지 못했어요.").assertIsDisplayed()
        compose.onNodeWithText("사${joiner}진${joiner}을 저${joiner}장${joiner}하${joiner}지 못${joiner}했${joiner}어${joiner}요.").assertDoesNotExist()
    }
}
