package com.syntaxerror.readingstamp.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.model.ChildProfile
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
    val profile: ChildProfile? = null,
    val name: String = "",
    val dailyGoalMin: Int = 10,
    val weeklyGoalDays: Int = 5,
    val audioUsageBytes: Long = 0L,
    val photoUsageBytes: Long = 0L,
    val sessionCount: Int = 0,
    val isBusy: Boolean = false,
    /** 불러오기 확인을 기다리는 백업 파일. 확인 창이 떠 있지 않으면 null. */
    val pendingImport: Uri? = null,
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
                repository.observeChildren()
            ) { settings, children -> settings to children }
                .collect { (settings, children) ->
                    val active = activeChild(children, settings)
                    _uiState.update { state ->
                        if (active != null && !profileLoaded) {
                            profileLoaded = true
                            state.withProfile(active).copy(settings = settings)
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
                .map { it.activeChildId }
                .distinctUntilChanged()
                .flatMapLatest { childId ->
                    if (childId == null) flowOf(emptyList()) else repository.observeSessions(childId)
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
                repository.saveChild(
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

    /** 고른 백업 파일은 바로 불러오지 않고, 기존 기록에 더해진다는 확인 창을 먼저 띄운다. */
    fun requestImport(uri: Uri) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(pendingImport = uri) }
    }

    fun confirmImport() {
        val uri = _uiState.value.pendingImport ?: return
        _uiState.update { it.copy(pendingImport = null) }
        importBackup(uri)
    }

    fun cancelImport() {
        _uiState.update { it.copy(pendingImport = null) }
    }

    private fun importBackup(uri: Uri) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            val result = backupManager.importFrom(uri)
            // 불러오기는 기록이 없던 지금 아이에게 가져온 아이의 이름·목표를 넣을 수 있다. 입력칸은 처음 한 번만 채우므로
            // 저장된 값으로 다시 채운다. 그러지 않으면 카드가 옛 목표를 보이고, 프로필 창의 [저장]이 옛 값으로 되돌린다.
            val child = if (result.success) {
                runCatching { activeChild(repository.getChildren(), settingsRepository.current()) }.getOrNull()
            } else {
                null
            }
            _uiState.update { state ->
                val refreshed = child?.let { state.withProfile(it) } ?: state
                refreshed.copy(isBusy = false, message = result.message)
            }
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

/** 지금 아이: 설정이 가리키는 아이, 없으면 첫 아이. */
private fun activeChild(children: List<ChildProfile>, settings: AppSettings): ChildProfile? =
    children.firstOrNull { it.id == settings.activeChildId } ?: children.firstOrNull()

/** 프로필 카드와 입력칸(이름·하루 목표·주간 목표)을 [child]에 저장된 값으로 채운다. */
private fun SettingsUiState.withProfile(child: ChildProfile): SettingsUiState = copy(
    profile = child,
    name = child.name,
    dailyGoalMin = child.dailyGoalMin,
    weeklyGoalDays = child.weeklyGoalDays
)
