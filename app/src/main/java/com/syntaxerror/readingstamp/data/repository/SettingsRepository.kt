package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.syntaxerror.readingstamp.data.model.UserRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** 앱 설정 값. */
data class AppSettings(
    val activeProfileId: Long = 0L,
    /** en-US / en-GB */
    val voiceLocale: String = VOICE_US,
    /** 0.7 / 0.85 / 1.0 */
    val speechRate: Float = 0.85f,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 19,
    val reminderMinute: Int = 30,
    val parentLockEnabled: Boolean = false,
    /** null이면 아직 역할을 고르지 않은 첫 실행 상태. */
    val role: UserRole? = null
) {
    val speechLocale: Locale
        get() = voiceLocale.toLocale()

    companion object {
        const val VOICE_US = "en-US"
        const val VOICE_UK = "en-GB"
        val SPEED_OPTIONS = listOf(0.7f, 0.85f, 1.0f)
    }
}

fun String.toLocale(): Locale = Locale.forLanguageTag(this)

/** SharedPreferences 기반 설정 저장소. */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun current(): AppSettings = _settings.value

    private fun read(): AppSettings = AppSettings(
        activeProfileId = prefs.getLong(KEY_ACTIVE_PROFILE, 0L),
        voiceLocale = prefs.getString(KEY_VOICE_LOCALE, AppSettings.VOICE_US)
            ?: AppSettings.VOICE_US,
        speechRate = prefs.getFloat(KEY_SPEECH_RATE, 0.85f),
        reminderEnabled = prefs.getBoolean(KEY_REMINDER_ENABLED, false),
        reminderHour = prefs.getInt(KEY_REMINDER_HOUR, 19),
        reminderMinute = prefs.getInt(KEY_REMINDER_MINUTE, 30),
        parentLockEnabled = prefs.getBoolean(KEY_PARENT_LOCK, false),
        role = UserRole.fromStorage(prefs.getString(KEY_ROLE, null))
    )

    private fun update(block: (AppSettings) -> AppSettings) {
        val next = block(_settings.value)
        prefs.edit().apply {
            putLong(KEY_ACTIVE_PROFILE, next.activeProfileId)
            putString(KEY_VOICE_LOCALE, next.voiceLocale)
            putFloat(KEY_SPEECH_RATE, next.speechRate)
            putBoolean(KEY_REMINDER_ENABLED, next.reminderEnabled)
            putInt(KEY_REMINDER_HOUR, next.reminderHour)
            putInt(KEY_REMINDER_MINUTE, next.reminderMinute)
            putBoolean(KEY_PARENT_LOCK, next.parentLockEnabled)
            if (next.role != null) putString(KEY_ROLE, next.role.storageKey)
            apply()
        }
        _settings.value = next
    }

    fun setActiveProfile(profileId: Long) = update { it.copy(activeProfileId = profileId) }

    fun setVoiceLocale(locale: String) = update {
        it.copy(voiceLocale = if (locale == AppSettings.VOICE_UK) locale else AppSettings.VOICE_US)
    }

    fun setSpeechRate(rate: Float) = update {
        it.copy(speechRate = rate.coerceIn(0.5f, 1.5f))
    }

    fun setReminder(enabled: Boolean, hour: Int = current().reminderHour, minute: Int = current().reminderMinute) =
        update { it.copy(reminderEnabled = enabled, reminderHour = hour, reminderMinute = minute) }

    fun setReminderTime(hour: Int, minute: Int) = update {
        it.copy(reminderHour = hour, reminderMinute = minute)
    }

    fun setParentLock(enabled: Boolean) = update { it.copy(parentLockEnabled = enabled) }

    /** 역할 선택·전환. 데이터는 그대로 두고 화면 구성만 바뀌다. */
    fun setRole(role: UserRole) = update { it.copy(role = role) }

    private companion object {
        const val PREFS_NAME = "readingstamp_settings"
        const val KEY_ACTIVE_PROFILE = "active_profile_id"
        const val KEY_VOICE_LOCALE = "voice_locale"
        const val KEY_SPEECH_RATE = "speech_rate"
        const val KEY_REMINDER_ENABLED = "reminder_enabled"
        const val KEY_REMINDER_HOUR = "reminder_hour"
        const val KEY_REMINDER_MINUTE = "reminder_minute"
        const val KEY_PARENT_LOCK = "parent_lock"
        const val KEY_ROLE = "user_role"
    }
}
