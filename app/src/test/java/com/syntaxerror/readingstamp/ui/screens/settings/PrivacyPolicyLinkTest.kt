package com.syntaxerror.readingstamp.ui.screens.settings

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.util.PRIVACY_POLICY_URL
import com.syntaxerror.readingstamp.util.openPrivacyPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * 설정 맨 아래 개인정보 안내 글 아래의 "개인정보 처리방침 보기" 줄과 방침을 여는 [openPrivacyPolicy](1.3.4).
 * 누르면 기본 브라우저로 방침 페이지를 연다. 브라우저가 없으면 앱이 멈추지 않고 짧은 안내만 보인다.
 */
@RunWith(RobolectricTestRunner::class)
class PrivacyPolicyLinkTest {

    @get:Rule
    val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun showRow() {
        compose.setContent {
            val snackbarHostState = remember { SnackbarHostState() }
            Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
                Box(Modifier.padding(padding)) { PrivacyPolicyLink(snackbarHostState) }
            }
        }
    }

    @Test
    fun `방침 주소는 공개된 방침 페이지다`() {
        assertEquals("https://seahpapa.github.io/reading-stamp/privacy.html", PRIVACY_POLICY_URL)
    }

    @Test
    fun `방침 줄이 보이고 누르면 방침 주소의 ACTION_VIEW 의도가 나간다`() {
        showRow()

        compose.onNodeWithText("개인정보 처리방침 보기").assertIsDisplayed().performClick()

        val intent = shadowOf(app).nextStartedActivity
        assertNotNull(intent)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Uri.parse(PRIVACY_POLICY_URL), intent.data)
        // 열렸으니 '열 수 없어요' 안내는 없다.
        compose.onNodeWithText("브라우저를 열 수 없어요.").assertDoesNotExist()
    }

    @Test
    fun `열 수 있는 브라우저가 없으면 앱이 멈추지 않고 짧은 안내가 보인다`() {
        // 인텐트를 받을 앱이 없는 기기: 실제로는 startActivity가 ActivityNotFoundException을 던진다.
        shadowOf(app).checkActivities(true)
        showRow()

        compose.onNodeWithText("개인정보 처리방침 보기").performClick()

        compose.onNodeWithText("브라우저를 열 수 없어요.").assertIsDisplayed()
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `openPrivacyPolicy는 브라우저가 있으면 true이고 방침 주소를 연다`() {
        assertTrue(openPrivacyPolicy(app))

        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Uri.parse(PRIVACY_POLICY_URL), intent.data)
        // 액티비티가 아닌 컨텍스트로 불러도 열리게 새 작업으로 띄운다.
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun `openPrivacyPolicy는 열 앱이 없으면 던지지 않고 false를 돌려준다`() {
        shadowOf(app).checkActivities(true)

        assertFalse(openPrivacyPolicy(app))
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
