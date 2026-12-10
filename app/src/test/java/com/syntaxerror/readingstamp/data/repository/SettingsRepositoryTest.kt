package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 설정 저장소 시험(Robolectric, 진짜 SharedPreferences). */
@RunWith(RobolectricTestRunner::class)
class SettingsRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `옛 역할·퀴즈 잠금 키는 지우고 부모 PIN 파일은 건드리지 않는다`() {
        // 1.2의 설정 파일에는 역할(user_role)과 퀴즈 잠금 스위치(parent_lock) 키가 남아 있다.
        val settingsFile = context.getSharedPreferences("readingstamp_settings", Context.MODE_PRIVATE)
        settingsFile.edit()
            .putString("user_role", "PARENT")
            .putBoolean("parent_lock", true)
            .putString("voice_locale", AppSettings.VOICE_UK)
            .commit()
        // 이름이 같은 다른 파일 "parent_lock"에는 부모 PIN 해시와 틀린 횟수가 있다.
        val pinFile = context.getSharedPreferences("parent_lock", Context.MODE_PRIVATE)
        pinFile.edit()
            .putString("pin_hash", "해시")
            .putLong("fail_count", 2L)
            .commit()

        val repository = SettingsRepository(context)
        // 설정을 하나 바꿔 써도 옛 키가 되살아나지 않는다.
        repository.setSpeechRate(1.0f)

        assertFalse(settingsFile.contains("user_role"))
        assertFalse(settingsFile.contains("parent_lock"))
        assertEquals(AppSettings.VOICE_UK, repository.current().voiceLocale)
        assertEquals("해시", pinFile.getString("pin_hash", null))
        assertEquals(2L, pinFile.getLong("fail_count", 0L))
    }

    @Test
    fun `가족 화면 시작 끝 표시는 처음 false이고 표시하면 같은 파일로 새로 만든 저장소에서도 true다`() {
        val repository = SettingsRepository(context)
        assertFalse(repository.current().familySetupDone)

        repository.markFamilySetupDone()

        assertTrue(repository.current().familySetupDone)
        assertTrue(SettingsRepository(context).current().familySetupDone)
    }

    @Test
    fun `다른 설정을 바꿔 써도 가족 화면 시작 끝 표시가 남는다`() {
        val repository = SettingsRepository(context)
        repository.markFamilySetupDone()

        repository.setSpeechRate(1.0f)

        assertTrue(repository.current().familySetupDone)
        assertTrue(SettingsRepository(context).current().familySetupDone)
    }

    @Test
    fun `알림 허락을 물었다는 표시는 처음 false이고 표시하면 같은 파일로 새로 만든 저장소에서도 true다`() {
        val repository = SettingsRepository(context)
        assertFalse(repository.current().notificationPermissionAsked)

        repository.markNotificationPermissionAsked()

        assertTrue(repository.current().notificationPermissionAsked)
        assertTrue(SettingsRepository(context).current().notificationPermissionAsked)
    }

    @Test
    fun `다른 설정을 바꿔 써도 알림 허락을 물었다는 표시가 남는다`() {
        val repository = SettingsRepository(context)
        repository.markNotificationPermissionAsked()

        repository.setSpeechRate(1.0f)
        repository.setReminder(enabled = true)

        assertTrue(repository.current().notificationPermissionAsked)
        assertTrue(SettingsRepository(context).current().notificationPermissionAsked)
    }

    @Test
    fun `알림 허락을 물었다는 표시를 하면 다른 설정 값은 그대로다`() {
        val repository = SettingsRepository(context)
        repository.setVoiceLocale(AppSettings.VOICE_UK)
        repository.setReminder(enabled = true, hour = 8, minute = 15)
        val before = repository.current()

        repository.markNotificationPermissionAsked()

        assertEquals(before.copy(notificationPermissionAsked = true), repository.current())
        assertEquals(before.copy(notificationPermissionAsked = true), SettingsRepository(context).current())
    }
}
