package com.syntaxerror.readingstamp.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.syntaxerror.readingstamp.media.recording.Take
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 저장 안 된 녹음 대화 상자. 1.3.4에서 세 단추 줄을 Row에서 FlowRow로 바꿨다(글자 1.3 × 폭 360dp에서 "이어서 하기"가 두 줄로
 * 꺾이던 것). 줄 모양은 시험으로 못 보므로, 여기서는 단추가 모두 보이고 각자 제 일을 하는지만 못 박는다.
 * 버리기는 한 번 더 물은 뒤에만 지운다(아이가 녹음을 잃지 않게).
 */
@RunWith(RobolectricTestRunner::class)
class RecordingRecoveryDialogTest {

    @get:Rule
    val compose = createComposeRule()

    private val take = Take(id = "t1", purpose = TakePurpose.NEW_SESSION, createdAt = 1L, updatedAt = 2L)

    @Test
    fun `세 단추가 모두 보이고 이어서 하기와 저장하기는 각자의 일을 한다`() {
        var resumed = 0
        var opened = 0
        var discarded = 0
        compose.setContent {
            RecordingRecoveryDialog(take, onResume = { resumed++ }, onOpen = { opened++ }, onDiscard = { discarded++ })
        }

        compose.onNodeWithText("저장 안 된 녹음이 있어요").assertIsDisplayed()
        compose.onNodeWithText("버리기").assertIsDisplayed()
        compose.onNodeWithText("저장하기").assertIsDisplayed().performClick()
        compose.onNodeWithText("이어서 하기").assertIsDisplayed().performClick()

        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals(1, resumed)
            assertEquals(0, discarded)
        }
    }

    @Test
    fun `버리기는 한 번 더 물은 뒤에만 지운다`() {
        var discarded = 0
        compose.setContent {
            RecordingRecoveryDialog(take, onResume = {}, onOpen = {}, onDiscard = { discarded++ })
        }

        compose.onNodeWithText("버리기").performClick()
        compose.onNodeWithText("녹음을 버릴까요?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, discarded) }

        compose.onNodeWithText("버리기").performClick()
        compose.runOnIdle { assertEquals(1, discarded) }
    }
}
