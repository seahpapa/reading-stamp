package com.syntaxerror.readingstamp.ui.screens.detail

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.AudioRecorderManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class DetailUiState(
    val session: ReadingSessionEntity? = null,
    val isLoading: Boolean = true,
    val checked: Boolean = false,
    val sticker: StickerType = StickerType.NONE,
    val note: String = "",
    val isSaving: Boolean = false,
    val message: String? = null,
    val deleted: Boolean = false
)

class DetailViewModel(
    private val repository: ReadingRepository,
    private val sessionId: Long,
    appContext: Context
) : ViewModel() {

    /** 상세 화면의 재생기. onCleared에서 해제한다. */
    val player: AudioPlayerManager = AudioPlayerManager(appContext)

    /** 아이 모드 재녹음용. onCleared에서 해제한다. */
    val recorder: AudioRecorderManager = AudioRecorderManager(appContext)
    val previewPlayer: AudioPlayerManager = AudioPlayerManager(appContext)

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private var loadedOnce = false

    init {
        viewModelScope.launch {
            repository.observeSession(sessionId).collect { session ->
                _uiState.update { state ->
                    when {
                        session == null -> state.copy(isLoading = false)
                        !loadedOnce -> {
                            loadedOnce = true
                            state.copy(
                                session = session,
                                isLoading = false,
                                checked = session.parentChecked,
                                sticker = session.stickerType,
                                note = session.parentNote.orEmpty()
                            )
                        }

                        else -> state.copy(session = session, isLoading = false)
                    }
                }
            }
        }
    }

    fun toggleChecked() {
        _uiState.update {
            it.copy(
                checked = !it.checked,
                sticker = if (it.checked) StickerType.NONE else it.sticker
            )
        }
    }

    fun selectSticker(sticker: StickerType) {
        _uiState.update {
            it.copy(sticker = if (it.sticker == sticker) StickerType.NONE else sticker)
        }
    }

    fun updateNote(note: String) {
        _uiState.update { it.copy(note = note.take(80)) }
    }

    fun saveReview() {
        val state = _uiState.value
        if (state.isSaving) return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            runCatching {
                repository.updateParentReview(
                    id = sessionId,
                    checked = state.checked,
                    sticker = state.sticker,
                    note = state.note
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        message = if (state.checked) "부모 확인을 저장했어요." else "확인 도장을 해제했어요."
                    )
                }
            }.onFailure {
                _uiState.update {
                    it.copy(isSaving = false, message = "저장하지 못했어요. 다시 시도해 주세요.")
                }
            }
        }
    }

    /** [onDeleted]는 파일까지 모두 지웠는지(성공 여부)를 받아 화면을 닫는다. */
    fun deleteSession(onDeleted: (filesRemoved: Boolean) -> Unit) {
        viewModelScope.launch {
            runCatching { repository.deleteSession(sessionId) }
                .onSuccess { filesRemoved ->
                    _uiState.update { it.copy(deleted = true) }
                    onDeleted(filesRemoved)
                }
                .onFailure {
                    _uiState.update { it.copy(message = "기록을 지우지 못했어요.") }
                }
        }
    }

    /**
     * 아이가 기존 기록의 녹음을 다시 올린다.
     * 부모 확인(도장·스티커·메모·확인 시각)은 '대기'로 초기화된다.
     */
    fun commitRecording(file: File, durationSec: Int) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            runCatching { repository.replaceRecording(sessionId, file.name, durationSec) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            checked = false,
                            sticker = StickerType.NONE,
                            note = "",
                            message = "녹음을 새로 올렸어요. 부모님 확인을 다시 기다려요."
                        )
                    }
                }
                .onFailure {
                    // DB에 반영되지 않은 새 파일은 남기지 않는다.
                    runCatching { file.delete() }
                    _uiState.update {
                        it.copy(isSaving = false, message = "녹음을 올리지 못했어요. 다시 시도해 주세요.")
                    }
                }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { player.release() }
        runCatching { recorder.release() }
        runCatching { previewPlayer.release() }
    }

    companion object {
        fun factory(
            repository: ReadingRepository,
            sessionId: Long,
            appContext: Context
        ) = viewModelFactory {
            initializer { DetailViewModel(repository, sessionId, appContext) }
        }
    }
}
