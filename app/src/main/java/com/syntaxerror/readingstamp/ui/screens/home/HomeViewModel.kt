package com.syntaxerror.readingstamp.ui.screens.home

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingStats
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.AudioRecorderManager
import com.syntaxerror.readingstamp.media.ExtractedText
import com.syntaxerror.readingstamp.media.OcrTextExtractor
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

data class HomeUiState(
    val profileId: Long = 0L,
    val profileName: String = "우리 아이",
    val dailyGoalMin: Int = 10,
    val stats: ReadingStats = ReadingStats(),
    val todaySessions: List<ReadingSessionEntity> = emptyList(),
    val recentTitles: List<String> = emptyList(),
    val category: ReadingCategory = ReadingCategory.BOOK,
    val title: String = "",
    val photoNames: List<String> = emptyList(),
    val extracted: ExtractedText? = null,
    val isExtracting: Boolean = false,
    val voiceLocale: String = "en-US",
    val speechRate: Float = 0.85f,
    val justSavedId: Long = 0L,
    val message: String? = null
) {
    val hasPhotos: Boolean get() = photoNames.isNotEmpty()
    val titleReady: Boolean get() = title.isNotBlank()
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: ReadingRepository,
    private val settingsRepository: SettingsRepository,
    private val files: FileStore,
    private val appContext: Context,
    private val ocr: OcrTextExtractor
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    // 화면 회전·탭 이동에도 녹음/재생/TTS 자원이 새지 않도록 ViewModel이 소유한다.
    val recorder: AudioRecorderManager = AudioRecorderManager(appContext)
    val previewPlayer: AudioPlayerManager = AudioPlayerManager(appContext)
    val tts: TtsNarrator = TtsNarrator(appContext)

    init {
        // 활성 프로필 결정
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                repository.observeProfiles()
            ) { settings, profiles -> settings to profiles }
                .collect { (settings, profiles) ->
                    val active = profiles.firstOrNull { it.id == settings.activeProfileId }
                        ?: profiles.firstOrNull()
                        ?: return@collect
                    if (settings.activeProfileId != active.id) {
                        settingsRepository.setActiveProfile(active.id)
                    }
                    _uiState.update {
                        it.copy(
                            profileId = active.id,
                            profileName = active.name,
                            dailyGoalMin = active.dailyGoalMin,
                            voiceLocale = settings.voiceLocale,
                            speechRate = settings.speechRate
                        )
                    }
                }
        }

        // 프로필별 기록 구독
        viewModelScope.launch {
            _uiState
                .map { it.profileId }
                .distinctUntilChanged()
                .flatMapLatest { profileId ->
                    if (profileId == 0L) flowOf(emptyList())
                    else repository.observeSessions(profileId)
                }
                .collect { sessions ->
                    applySessions(sessions)
                }
        }

        // 최근 책 제목
        viewModelScope.launch {
            _uiState
                .map { it.profileId }
                .distinctUntilChanged()
                .flatMapLatest { profileId ->
                    if (profileId == 0L) flowOf(emptyList())
                    else repository.observeRecentTitles(profileId, 8)
                }
                .collect { titles ->
                    _uiState.update { it.copy(recentTitles = titles) }
                }
        }

        // 음성 설정 변경 반영
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update {
                    it.copy(
                        voiceLocale = settings.voiceLocale,
                        speechRate = settings.speechRate
                    )
                }
            }
        }
    }

    private fun applySessions(sessions: List<ReadingSessionEntity>) {
        val today = LocalDate.now()
        val todayText = today.toDbDate()
        _uiState.update { state ->
            state.copy(
                stats = repository.computeStats(sessions, today),
                todaySessions = sessions.filter { it.date == todayText }
                    .sortedByDescending { it.createdAt }
            )
        }
    }

    // ------------------------------------------------------------- 입력

    fun selectCategory(category: ReadingCategory) {
        _uiState.update { it.copy(category = category) }
    }

    fun updateTitle(title: String) {
        _uiState.update { it.copy(title = title.take(60)) }
    }

    fun useRecentTitle(title: String) {
        _uiState.update { it.copy(title = title) }
    }

    fun addCameraPhoto(tempFile: File) {
        viewModelScope.launch(Dispatchers.IO) {
            val name = files.commitCameraPhoto(tempFile)
            if (name != null) {
                _uiState.update { state ->
                    if (state.photoNames.size >= MAX_PHOTOS) {
                        files.deletePhoto(name)
                        state.copy(message = "사진은 최대 ${MAX_PHOTOS}장까지 붙일 수 있어요.")
                    } else {
                        state.copy(
                            photoNames = state.photoNames + name,
                            extracted = null,
                            message = null
                        )
                    }
                }
            }
        }
    }

    fun addPhotosFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val added = mutableListOf<String>()
            for (uri in uris) {
                if (_uiState.value.photoNames.size + added.size >= MAX_PHOTOS) break
                files.importPhoto(uri)?.let { added += it }
            }
            _uiState.update { state ->
                state.copy(
                    photoNames = (state.photoNames + added).take(MAX_PHOTOS),
                    extracted = null,
                    message = if (added.isEmpty()) "사진을 불러오지 못했어요." else null
                )
            }
        }
    }

    fun removePhoto(name: String) {
        files.deletePhoto(name)
        _uiState.update { state ->
            state.copy(
                photoNames = state.photoNames - name,
                extracted = if (state.photoNames.size <= 1) null else state.extracted
            )
        }
    }

    // ------------------------------------------------------------- OCR

    fun extractTextIfNeeded() {
        val state = _uiState.value
        if (state.isExtracting) return
        if (state.extracted != null) return
        if (!state.hasPhotos) return
        extractText()
    }

    fun extractText() {
        val state = _uiState.value
        if (state.isExtracting || !state.hasPhotos) return
        val photoFiles = files.resolvePhotos(state.photoNames)
        if (photoFiles.isEmpty()) {
            _uiState.update { it.copy(message = "사진 파일을 찾을 수 없어요.") }
            return
        }
        _uiState.update { it.copy(isExtracting = true) }
        viewModelScope.launch {
            val result = runCatching { ocr.extract(photoFiles) }
            withContext(Dispatchers.Main) {
                result.onSuccess { extracted ->
                    _uiState.update {
                        it.copy(isExtracting = false, extracted = extracted)
                    }
                }.onFailure {
                    _uiState.update {
                        it.copy(
                            isExtracting = false,
                            message = "본문을 읽지 못했어요. 사진을 다시 찍어 주세요."
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------- 저장

    /** 녹음 파일을 세션으로 저장한다. 제목이 비어 있으면 저장하지 않는다. */
    fun saveRecorded(file: File, durationSec: Int) {
        val state = _uiState.value
        val title = state.title.trim()
        if (title.isEmpty()) {
            _uiState.update { it.copy(message = "책 제목을 먼저 입력해 주세요.") }
            return
        }
        if (state.profileId == 0L) {
            _uiState.update { it.copy(message = "프로필을 준비하는 중이에요. 잠시 후 다시 시도해 주세요.") }
            return
        }
        viewModelScope.launch {
            val session = ReadingSessionEntity(
                profileId = state.profileId,
                date = LocalDate.now().toDbDate(),
                category = state.category,
                title = title,
                audioPath = file.name,
                durationSec = durationSec.coerceAtLeast(1),
                photoPaths = state.photoNames,
                extractedText = state.extracted?.rawText,
                createdAt = System.currentTimeMillis()
            )
            runCatching { repository.saveSession(session) }
                .onSuccess { id ->
                    _uiState.update { it.copy(justSavedId = id) }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(message = "저장에 실패했어요. 다시 시도해 주세요.")
                    }
                }
        }
    }

    /** 출석 도장 팝업에서 아이가 고른 별점을 저장하고 입력 폼을 비운다. */
    fun completeSave(rating: Int) {
        val id = _uiState.value.justSavedId
        viewModelScope.launch {
            if (id != 0L && rating in 1..3) {
                repository.updateSelfRating(id, rating)
            }
            _uiState.update {
                it.copy(
                    justSavedId = 0L,
                    title = "",
                    photoNames = emptyList(),
                    extracted = null,
                    message = "오늘의 리딩을 저장했어요. 부모님 확인을 기다려요."
                )
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { recorder.release() }
        runCatching { previewPlayer.release() }
        runCatching { tts.shutdown() }
        runCatching { ocr.close() }
    }

    companion object {
        const val MAX_PHOTOS = 3

        fun factory(
            repository: ReadingRepository,
            settingsRepository: SettingsRepository,
            files: FileStore,
            appContext: Context,
            ocr: OcrTextExtractor
        ) = viewModelFactory {
            initializer {
                HomeViewModel(repository, settingsRepository, files, appContext, ocr)
            }
        }
    }
}
