package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** 앱 설정 값. */
data class AppSettings(
    /** 지금 보고 있는 아이. 아직 정하지 않았으면 null. */
    val activeChildId: String? = null,
    /** en-US / en-GB */
    val voiceLocale: String = VOICE_US,
    /** 0.7 / 0.85 / 1.0 */
    val speechRate: Float = 0.85f,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 19,
    val reminderMinute: Int = 30,
    /** 부모 문을 끈 판(1.3.1)에서 처음 시작의 아이 등록을 끝냈는지. 한 번 true가 되면 다시 묻지 않는다. */
    val familySetupDone: Boolean = false,
    /**
     * 첫 녹음 때 알림 허락을 이미 물었는지(1.3.4). 안드로이드 13 이상에서 녹음을 시작할 때 마이크 허락 다음에 알림 허락을 한 번만
     * 묻기 위한 표시다. 허락 창을 띄우기 전에 적어서, 창이 떠 있는 동안 화면이 돌아가도 두 번 묻지 않는다. 한 번 true가 되면
     * 되돌리지 않는다. 설정의 매일 리딩 알림 스위치가 알림 허락을 묻는 것과는 따로다.
     */
    val notificationPermissionAsked: Boolean = false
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

    init {
        // 1.2까지 쓰던 키를 지운다.
        // - 지금 아이를 Long id로 담던 키: 아이 id가 UUID 문자열로 바뀌어 옛 값은 아무 아이도 가리키지 않는다.
        //   지우고 나면 지금 아이가 비고, 앱이 켜질 때 기록이 가장 최근인 아이로 다시 정해진다(ReadingRepository.resolveActiveChild).
        // - 역할 키와 퀴즈 잠금 스위치 키: 역할은 이제 저장하지 않고(앱을 켜면 늘 아이 화면), 부모 화면은 부모 PIN으로 연다.
        val legacyKeys = listOf(KEY_LEGACY_ACTIVE_PROFILE, KEY_LEGACY_ROLE, KEY_LEGACY_PARENT_LOCK)
            .filter(prefs::contains)
        if (legacyKeys.isNotEmpty()) {
            val editor = prefs.edit()
            legacyKeys.forEach { editor.remove(it) }
            editor.apply()
        }
    }

    fun current(): AppSettings = _settings.value

    private fun read(): AppSettings = AppSettings(
        activeChildId = prefs.getString(KEY_ACTIVE_CHILD, null),
        voiceLocale = prefs.getString(KEY_VOICE_LOCALE, AppSettings.VOICE_US)
            ?: AppSettings.VOICE_US,
        speechRate = prefs.getFloat(KEY_SPEECH_RATE, 0.85f),
        reminderEnabled = prefs.getBoolean(KEY_REMINDER_ENABLED, false),
        reminderHour = prefs.getInt(KEY_REMINDER_HOUR, 19),
        reminderMinute = prefs.getInt(KEY_REMINDER_MINUTE, 30),
        familySetupDone = prefs.getBoolean(KEY_FAMILY_SETUP_DONE, false),
        notificationPermissionAsked = prefs.getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)
    )

    private fun update(block: (AppSettings) -> AppSettings) {
        val next = block(_settings.value)
        prefs.edit().apply {
            if (next.activeChildId != null) {
                putString(KEY_ACTIVE_CHILD, next.activeChildId)
            } else {
                remove(KEY_ACTIVE_CHILD)
            }
            putString(KEY_VOICE_LOCALE, next.voiceLocale)
            putFloat(KEY_SPEECH_RATE, next.speechRate)
            putBoolean(KEY_REMINDER_ENABLED, next.reminderEnabled)
            putInt(KEY_REMINDER_HOUR, next.reminderHour)
            putInt(KEY_REMINDER_MINUTE, next.reminderMinute)
            putBoolean(KEY_FAMILY_SETUP_DONE, next.familySetupDone)
            putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, next.notificationPermissionAsked)
            apply()
        }
        _settings.value = next
    }

    fun setActiveChild(id: String) = update { it.copy(activeChildId = id) }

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

    /** 부모 문을 끈 판에서 처음 시작의 아이 등록을 마쳤다고 적는다. 되돌리는 길은 없다. */
    fun markFamilySetupDone() = update { it.copy(familySetupDone = true) }

    /** 첫 녹음 때 알림 허락을 물었다고 적는다. 허락 창을 띄우기 전에 부른다. 되돌리는 길은 없다. */
    fun markNotificationPermissionAsked() = update { it.copy(notificationPermissionAsked = true) }

    private companion object {
        const val PREFS_NAME = "readingstamp_settings"
        /** 지금 아이의 id(UUID 문자열). 아직 정하지 않았으면 키가 없다. */
        const val KEY_ACTIVE_CHILD = "active_child_id"
        /** 1.2까지 지금 아이를 Long id로 담던 옛 키. 시작할 때 지운다. */
        const val KEY_LEGACY_ACTIVE_PROFILE = "active_profile_id"
        const val KEY_VOICE_LOCALE = "voice_locale"
        const val KEY_SPEECH_RATE = "speech_rate"
        const val KEY_REMINDER_ENABLED = "reminder_enabled"
        const val KEY_REMINDER_HOUR = "reminder_hour"
        const val KEY_REMINDER_MINUTE = "reminder_minute"
        /** 부모 문을 끈 판(1.3.1)에서 처음 시작의 아이 등록을 끝냈는지. */
        const val KEY_FAMILY_SETUP_DONE = "family_setup_done"
        /** 첫 녹음 때 알림 허락을 이미 물었는지(1.3.4). */
        const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"
        /** 1.2까지 고른 역할(부모·아이)을 담던 옛 키. 시작할 때 지운다. */
        const val KEY_LEGACY_ROLE = "user_role"
        /**
         * 1.2의 퀴즈 잠금 스위치를 담던 옛 키. 시작할 때 이 설정 파일에서만 지운다.
         * 부모 PIN이 든 SharedPreferences 파일 이름도 "parent_lock"이지만 다른 파일이다. 그 파일은 건드리지 않는다.
         */
        const val KEY_LEGACY_PARENT_LOCK = "parent_lock"
    }
}
