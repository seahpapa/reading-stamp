package com.syntaxerror.readingstamp.ui.components

import android.Manifest
import android.app.Application
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * 녹음을 시작하는 세 길(오늘 리딩, 기록 상세의 다시 녹음, 저장 안 된 녹음 이어서 하기)이 함께 쓰는 권한 차례
 * [rememberRecordingStarter](1.3.4): 마이크 → (안드로이드 13 이상이고 알림을 허락하지 않았고 아직 묻지 않았으면) 알림 한 번 → 녹음 시작.
 * 진짜 권한 창 대신 시험이 답하는 등록소를 끼워서, 무슨 권한을 어떤 차례로 물었는지와 녹음을 시작했는지를 본다.
 * 시험 기기는 안드로이드 14(API 34)다.
 */
@RunWith(RobolectricTestRunner::class)
class RecordingStarterTest {

    @get:Rule
    val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val settings = SettingsRepository(app)

    private val mic = Manifest.permission.RECORD_AUDIO
    private val notification = Manifest.permission.POST_NOTIFICATIONS

    // 권한 창 대신 시험이 답한다. 창이 열릴 때마다 권한 이름을 적고, 정해 둔 대로 답한다. holding에 든 권한은 답하지 않고 붙잡아 둔다.
    private val asked = mutableListOf<String>()
    private val savedWhenNotificationAsked = mutableListOf<Boolean>()
    private var micAnswer = true
    private var notificationAnswer = false
    private val holding = mutableSetOf<String>()
    private val heldCodes = mutableMapOf<String, Int>()

    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?
        ) {
            val permission = input as String
            asked += permission
            if (permission == notification) {
                // 알림 창이 뜨는 그 순간에 '물었음'이 이미 저장돼 있어야 한다.
                savedWhenNotificationAsked += settings.current().notificationPermissionAsked
            }
            if (permission in holding) {
                heldCodes[permission] = requestCode
            } else {
                val answer = if (permission == mic) micAnswer else notificationAnswer
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, answer as O)
            }
        }
    }
    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry = registry
    }

    // 화면이 부른 쪽의 일: 녹음을 시작한 것(무엇을 하려 했는지), 마이크를 거절당한 횟수.
    private val started = mutableListOf<String>()
    private var micDenied = 0
    private var starter: ((String) -> Unit)? = null

    @Composable
    private fun Starter() {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
            starter = rememberRecordingStarter(
                settings = settings,
                onMicDenied = { micDenied++ },
                onStart = { action -> started += action }
            )
        }
    }

    private fun show() = compose.setContent { Starter() }

    /** 아이가 녹음 단추([action])를 누른다. */
    private fun press(action: String) = compose.runOnIdle { starter!!(action) }

    private fun systemPermissions(micGranted: Boolean, notificationGranted: Boolean) {
        val shadow = shadowOf(app)
        if (micGranted) shadow.grantPermissions(mic) else shadow.denyPermissions(mic)
        if (notificationGranted) shadow.grantPermissions(notification) else shadow.denyPermissions(notification)
    }

    @Test
    fun `마이크를 허락하면 알림을 한 번 묻고, 알림을 거절해도 녹음을 시작한다`() {
        systemPermissions(micGranted = false, notificationGranted = false)
        micAnswer = true
        notificationAnswer = false
        show()

        press("start")

        assertEquals(listOf(mic, notification), asked)
        assertEquals(listOf("start"), started)
        assertEquals(0, micDenied)
        assertTrue(settings.current().notificationPermissionAsked)
    }

    @Test
    fun `알림을 허락해도 녹음을 시작한다`() {
        systemPermissions(micGranted = false, notificationGranted = false)
        micAnswer = true
        notificationAnswer = true
        show()

        press("start")

        assertEquals(listOf(mic, notification), asked)
        assertEquals(listOf("start"), started)
    }

    @Test
    fun `마이크를 거절하면 알림을 묻지 않고 녹음도 시작하지 않는다`() {
        systemPermissions(micGranted = false, notificationGranted = false)
        micAnswer = false
        show()

        press("start")

        assertEquals(listOf(mic), asked)
        assertTrue(started.isEmpty())
        assertEquals(1, micDenied)
        // 알림은 묻지 않았으니 물은 것으로 치지 않는다.
        assertFalse(settings.current().notificationPermissionAsked)
    }

    @Test
    fun `마이크를 거절했다가 나중에 허락하면 그때 알림을 묻고 녹음을 시작한다`() {
        systemPermissions(micGranted = false, notificationGranted = false)
        micAnswer = false
        show()
        press("start")

        micAnswer = true
        press("start")

        assertEquals(listOf(mic, mic, notification), asked)
        assertEquals(listOf("start"), started)
        assertEquals(1, micDenied)
    }

    @Test
    fun `마이크를 이미 허락했어도 알림을 아직 묻지 않았으면 한 번 묻고 시작한다`() {
        // 1.3.3에서 올린 기기: 마이크는 허락돼 있고 알림은 한 번도 묻지 않았다.
        systemPermissions(micGranted = true, notificationGranted = false)
        show()

        press("start")

        assertEquals(listOf(notification), asked)
        assertEquals(listOf("start"), started)
        assertTrue(settings.current().notificationPermissionAsked)
    }

    @Test
    fun `물었음은 알림 창이 뜨기 전에 저장한다`() {
        systemPermissions(micGranted = true, notificationGranted = false)
        show()

        press("start")

        assertEquals(listOf(true), savedWhenNotificationAsked)
    }

    @Test
    fun `알림을 한 번 물은 뒤에는 어느 길로 시작해도 다시 묻지 않는다`() {
        systemPermissions(micGranted = false, notificationGranted = false)
        micAnswer = true
        notificationAnswer = false
        show()
        press("start")
        // 알림은 거절했으니 시스템에는 아직 허락이 없다. 마이크는 방금 허락한 것으로 친다.
        systemPermissions(micGranted = true, notificationGranted = false)

        press("retake")
        press("start")

        assertEquals(listOf(mic, notification), asked)
        assertEquals(listOf("start", "retake", "start"), started)
    }

    @Test
    fun `알림을 이미 허락했으면 묻지 않고 바로 시작한다`() {
        systemPermissions(micGranted = true, notificationGranted = true)
        show()

        press("start")

        assertTrue(asked.isEmpty())
        assertEquals(listOf("start"), started)
        // 묻지 않았으니 저장하지도 않는다.
        assertFalse(settings.current().notificationPermissionAsked)
    }

    @Test
    fun `알림 창이 떠 있는 동안 화면이 다시 만들어져도 다시 묻지 않고, 결과가 오면 하려던 일을 시작한다`() {
        systemPermissions(micGranted = true, notificationGranted = false)
        holding += notification
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Starter() }

        press("retake")
        assertEquals(listOf(notification), asked)
        // 알림 창이 답하기 전에는 녹음을 시작하지 않는다.
        assertTrue(started.isEmpty())

        // 화면 회전처럼 화면을 저장했다 다시 만든다.
        restoration.emulateSavedInstanceStateRestore()

        // 다시 만든 화면으로 답이 온다. 거절이어도 하려던 일을 한다.
        compose.runOnIdle { registry.dispatchResult(heldCodes.getValue(notification), false) }
        assertEquals(listOf("retake"), started)
        assertEquals(listOf(notification), asked)

        // 이미 물었으니 다음에는 묻지 않는다.
        press("start")
        assertEquals(listOf(notification), asked)
        assertEquals(listOf("retake", "start"), started)
    }

    @Test
    fun `화면이 없는 사이 마이크 창의 답이 먼저 오면, 화면이 다시 만들어질 때 그 답으로 알림 창을 띄우고 시작한다`() {
        // 화면 회전 중에 허락 창의 답이 새 화면보다 먼저 온다. 답은 맡겨 두었다가 새 화면이 런처를 등록하는 순간 전해지고,
        // 그 답으로 바로 알림 창을 띄우므로 알림 런처도 그 전에 등록돼 있어야 한다.
        systemPermissions(micGranted = false, notificationGranted = false)
        holding += mic
        var visible by mutableStateOf(true)
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (visible) holder.SaveableStateProvider("starter") { Starter() }
        }
        press("start")
        assertEquals(listOf(mic), asked)

        compose.runOnIdle { visible = false }
        compose.runOnIdle { registry.dispatchResult(heldCodes.getValue(mic), true) }
        assertTrue(started.isEmpty())

        compose.runOnIdle { visible = true }
        compose.waitForIdle()

        assertEquals(listOf(mic, notification), asked)
        assertEquals(listOf("start"), started)
        assertEquals(0, micDenied)
    }

    @Test
    fun `마이크 창이 떠 있는 동안 화면이 다시 만들어져도 결과가 오면 이어서 알림을 묻고 시작한다`() {
        systemPermissions(micGranted = false, notificationGranted = false)
        holding += mic
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Starter() }

        press("start")
        assertEquals(listOf(mic), asked)

        restoration.emulateSavedInstanceStateRestore()

        compose.runOnIdle { registry.dispatchResult(heldCodes.getValue(mic), true) }
        assertEquals(listOf(mic, notification), asked)
        assertEquals(listOf("start"), started)
        assertEquals(0, micDenied)
    }
}
