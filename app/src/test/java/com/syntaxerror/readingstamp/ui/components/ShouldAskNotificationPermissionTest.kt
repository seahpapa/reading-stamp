package com.syntaxerror.readingstamp.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 첫 녹음 때 알림 허락을 물을지 정하는 순수 규칙(1.3.4). 안드로이드 13(API 33) 이상이고, 아직 허락하지 않았고,
 * 이 규칙으로 물은 적이 없을 때만 묻는다. 마이크를 허락한 뒤에 쓰는 규칙이라 마이크는 여기서 보지 않는다.
 */
class ShouldAskNotificationPermissionTest {

    @Test
    fun `안드로이드 13에서 허락하지 않았고 아직 묻지 않았으면 묻는다`() {
        assertTrue(shouldAskNotificationPermission(sdkInt = 33, granted = false, alreadyAsked = false))
    }

    @Test
    fun `안드로이드 12 이하에서는 묻지 않는다`() {
        assertFalse(shouldAskNotificationPermission(sdkInt = 32, granted = false, alreadyAsked = false))
        assertFalse(shouldAskNotificationPermission(sdkInt = 31, granted = false, alreadyAsked = false))
        // 앱이 지원하는 가장 낮은 판(안드로이드 8)에서도 묻지 않는다.
        assertFalse(shouldAskNotificationPermission(sdkInt = 26, granted = false, alreadyAsked = false))
    }

    @Test
    fun `이미 허락했으면 묻지 않는다`() {
        assertFalse(shouldAskNotificationPermission(sdkInt = 33, granted = true, alreadyAsked = false))
    }

    @Test
    fun `이미 물었으면 묻지 않는다`() {
        assertFalse(shouldAskNotificationPermission(sdkInt = 33, granted = false, alreadyAsked = true))
    }

    @Test
    fun `안드로이드 14 이상도 같은 조건이면 묻는다`() {
        assertTrue(shouldAskNotificationPermission(sdkInt = 34, granted = false, alreadyAsked = false))
        assertTrue(shouldAskNotificationPermission(sdkInt = 36, granted = false, alreadyAsked = false))
    }

    @Test
    fun `허락했고 물은 적도 있으면 어느 판에서도 묻지 않는다`() {
        for (sdkInt in listOf(26, 32, 33, 34, 36)) {
            assertFalse(shouldAskNotificationPermission(sdkInt = sdkInt, granted = true, alreadyAsked = true))
        }
    }
}
