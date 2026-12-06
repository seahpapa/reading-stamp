package com.syntaxerror.readingstamp.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.local.ChildProfileEntity
import com.syntaxerror.readingstamp.data.repository.AppSettings
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.util.ReminderScheduler
import com.syntaxerror.readingstamp.util.ZipBackupManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val profile: ChildProfileEntity? = null,
    val name: String = "",
    val dailyGoalMin: Int = 10,
    val weeklyGoalDays: Int = 5,
    val audioUsageBytes: Long = 0L,
    val photoUsageBytes: Long = 0L,
    val sessionCount: Int = 0,
    val isBusy: Boolean = false,
    val message: String? = null
) {
    val reminderTimeText: String
        get() = "%02d:%02d".format(settings.reminderHour, settings.reminderMinute)
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val repository: ReadingRepository,
    private val settingsRepository: SettingsRepository,
    private val backupManager: ZipBackupManager,
    private val appContext: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    /** 원어민 목소리 미리듣기용 TTS. onCleared에서 해제한다. */
    val tts: TtsNarrator = TtsNarrator(appContext)

    private var profileLoaded = false

    init {
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                repository.observeProfiles()
            ) { settings, profiles -> settings to profiles }
                .collect { (settings, profiles) ->
                    val active = profiles.firstOrNull { it.id == settings.activeProfileId }
                        ?: profiles.firstOrNull()
                    _uiState.update { state ->
                        if (active != null && !profileLoaded) {
                            profileLoaded = true
                            state.copy(
                                settings = settings,
                                profile = active,
                                name = active.name,
                                dailyGoalMin = active.dailyGoalMin,
                                weeklyGoalDays = active.weeklyGoalDays
                            )
                        } else {
                            state.copy(settings = settings, profile = active ?: state.profile)
                        }
                    }
                }
        }
        refreshStorage()

        // 저장 공간 행에 보여 줄 녹음 건수
        viewModelScope.launch {
            settingsRepository.settings
                .map { it.activeProfileId }
                .distinctUntilChanged()
                .flatMapLatest { profileId ->
                    if (profileId == 0L) flowOf(emptyList()) else repository.observeSessions(profileId)
                }
                .collect { sessions ->
                    _uiState.update { it.copy(sessionCount = sessions.size) }
                }
        }
    }

    fun updateName(name: String) {
        _uiState.update { it.copy(name = name.take(20)) }
    }

    fun setDailyGoal(minutes: Int) {
        _uiState.update { it.copy(dailyGoalMin = minutes) }
    }

    fun setWeeklyGoal(days: Int) {
        _uiState.update { it.copy(weeklyGoalDays = days) }
    }

    fun saveProfile() {
        val state = _uiState.value
        val profile = state.profile ?: return
        val name = state.name.trim().ifBlank { profile.name }
        viewModelScope.launch {
            runCatching {
                repository.saveProfile(
                    profile.copy(
                        name = name,
                        dailyGoalMin = state.dailyGoalMin,
                        weeklyGoalDays = state.weeklyGoalDays
                    )
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        profile = profile.copy(
                            name = name,
                            dailyGoalMin = state.dailyGoalMin,
                            weeklyGoalDays = state.weeklyGoalDays
                        ),
                        message = "자녀 프로필을 저장했어요."
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(message = "저장하지 못했어요.") }
            }
        }
    }

    // ------------------------------------------------------------- 음성

    fun setVoiceLocale(locale: String) {
        settingsRepository.setVoiceLocale(locale)
        _uiState.update {
            it.copy(
                message = if (locale == AppSettings.VOICE_UK) {
                    "영국식 발음(en-GB)으로 설정했어요."
                } else {
                    "미국식 발음(en-US)으로 설정했어요."
                }
            )
        }
    }

    fun setSpeechRate(rate: Float) {
        settingsRepository.setSpeechRate(rate)
    }

    // ------------------------------------------------------------- 알림

    fun setReminderEnabled(enabled: Boolean) {
        settingsRepository.setReminder(enabled)
        ReminderScheduler.sync(appContext, settingsRepository.current())
        _uiState.update {
            it.copy(
                message = if (enabled) {
                    "매일 ${it.reminderTimeText}에 리딩을 알려드릴게요."
                } else {
                    "리딩 알림을 껐어요."
                }
            )
        }
    }

    fun setReminderTime(hour: Int, minute: Int) {
        settingsRepository.setReminderTime(hour, minute)
        val current = settingsRepository.current()
        if (current.reminderEnabled) {
            ReminderScheduler.sync(appContext, current)
        }
        _uiState.update {
            it.copy(message = "알림 시간을 ${"%02d:%02d".format(hour, minute)}로 바꿨어요.")
        }
    }

    // ------------------------------------------------------------- 부모 잠금

    fun setParentLock(enabled: Boolean) {
        settingsRepository.setParentLock(enabled)
        _uiState.update {
            it.copy(
                message = if (enabled) {
                    "부모 잠금을 켰어요. 설정 변경과 기록 삭제 시 곱셈 퀴즈가 나와요."
                } else {
                    "부모 잠금을 껐어요."
                }
            )
        }
    }

    // ------------------------------------------------------------- 백업

    fun exportBackup(uri: Uri) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            val result = backupManager.exportTo(uri)
            _uiState.update { it.copy(isBusy = false, message = result.message) }
            refreshStorage()
        }
    }

    fun importBackup(uri: Uri) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            val result = backupManager.importFrom(uri)
            _uiState.update { it.copy(isBusy = false, message = result.message) }
            refreshStorage()
        }
    }

    fun refreshStorage() {
        viewModelScope.launch {
            val audio = repository.audioUsageBytes()
            val photos = repository.photoUsageBytes()
            _uiState.update { it.copy(audioUsageBytes = audio, photoUsageBytes = photos) }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { tts.shutdown() }
    }

    fun sampleTimeText(): String {
        val settings = _uiState.value.settings
        return LocalTime.of(settings.reminderHour, settings.reminderMinute).toString()
    }

    companion object {
        fun factory(
            repository: ReadingRepository,
            settingsRepository: SettingsRepository,
            backupManager: ZipBackupManager,
            appContext: Context
        ) = viewModelFactory {
            initializer {
                SettingsViewModel(repository, settingsRepository, backupManager, appContext)
            }
        }
    }
}
