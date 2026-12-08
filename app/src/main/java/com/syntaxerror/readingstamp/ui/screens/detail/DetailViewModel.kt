package com.syntaxerror.readingstamp.ui.screens.detail

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.model.NewSession
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.model.SavedAudio
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.repository.AddVersionResult
import com.syntaxerror.readingstamp.data.repository.DeleteResult
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.recording.RecorderHub
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.RecordingUiState
import com.syntaxerror.readingstamp.media.recording.TakeDraft
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DetailUiState(
    val session: ReadingSession? = null,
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
    val sessionId: String,
    appContext: Context,
    private val recorder: RecorderHub,
    private val settings: SettingsRepository
) : ViewModel() {

    /** 상세 화면의 재생기. onCleared에서 해제한다. */
    val player: AudioPlayerManager = AudioPlayerManager(appContext)

    /** 다시 녹음한 것을 미리 듣는 재생기. onCleared에서 해제한다. */
    val previewPlayer: AudioPlayerManager = AudioPlayerManager(appContext)

    /** 앱에 하나뿐인 녹음의 상태. 녹음은 서비스가 하므로 이 화면이 사라져도 이어진다. */
    val recording: StateFlow<RecordingUiState> = recorder.state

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
        _uiState.update { it.copy(note = note.take(ReviewLoop.MEMO_MAX)) }
    }

    /** 확인 도장이 켜져 있으면 확인을 저장하고, 꺼져 있으면 확인을 푼다. */
    fun saveReview() {
        val state = _uiState.value
        if (state.isSaving) return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            runCatching {
                if (state.checked) {
                    repository.saveReview(sessionId, state.sticker, state.note)
                } else {
                    repository.cancelReview(sessionId)
                }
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

    /**
     * 기록을 지운다. [byParent]는 부모 화면에서 지우는지다. 아이 화면에서는 확인 전의 기록만 지워진다.
     * 지웠거나 이미 없으면 [onDeleted]로 화면을 닫고, 아이가 확인된 기록을 지우려 하면 안내만 보인다.
     */
    fun deleteSession(byParent: Boolean, onDeleted: () -> Unit) {
        viewModelScope.launch {
            runCatching { repository.deleteSession(sessionId, byParent) }
                .onSuccess { result ->
                    when (result) {
                        DeleteResult.DELETED, DeleteResult.NOT_FOUND -> {
                            _uiState.update { it.copy(deleted = true) }
                            onDeleted()
                        }

                        DeleteResult.NOT_ALLOWED -> _uiState.update {
                            it.copy(message = "확인된 기록은 부모님만 지울 수 있어요.")
                        }
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(message = "기록을 지우지 못했어요.") }
                }
        }
    }

    // ------------------------------------------------------------- 다시 녹음(아이 화면)

    /** 이 기록에 다시 녹음하기 시작한다(새 판이 될 녹음). 마이크 권한은 화면이 먼저 받는다. */
    fun startRerecord() {
        val session = _uiState.value.session
        player.pause()
        previewPlayer.stop()
        // 초안은 '저장 안 된 녹음' 창에 무슨 녹음인지 보이는 데만 쓴다. 사진은 기록에 이미 있으니 넣지 않는다.
        val draft = TakeDraft(
            title = session?.title.orEmpty(),
            category = session?.category?.code ?: TakeDraft().category
        )
        recorder.start(TakePurpose.RERECORD, sessionId, draft)
    }

    /** 멈춘 녹음을 버리고 곧바로 다시 녹음한다. */
    fun retakeRerecord() {
        ownTakeId()?.let(recorder::discard)
        startRerecord()
    }

    /** 멈춘 녹음을 버린다. 기록의 녹음은 그대로다. */
    fun discardRerecord() {
        previewPlayer.stop()
        ownTakeId()?.let(recorder::discard)
    }

    // 허브가 쥔 이 기록의 다시 녹음 묶음. 허브가 다른 녹음을 쥐고 있거나 녹음이 없으면 null이다.
    private fun ownTakeId(): String? = recorder.state.value
        .takeIf { it.phase != RecordingPhase.IDLE && it.purpose == TakePurpose.RERECORD && it.sessionId == sessionId }
        ?.takeId

    /**
     * 다시 녹음한 소리를 새 판으로 올린다. 부모님이 확인하기 전에만 되고, 새 판이 확인 대기가 된다.
     * 저장은 두 단계다. 허브가 녹음을 보관 폴더에 두고 녹음 묶음에 그 이름을 적으면([RecorderHub.commit]) 판을 더하고,
     * 판이 그 녹음을 가리킨 뒤에야 녹음 묶음을 지운다([RecorderHub.completeCommit]).
     * 다시 녹음하는 사이 부모님이 그 기록을 확인했거나 지웠으면 녹음을 버리지 않는다. 그 기록의 제목·종류로 오늘 새 기록을
     * 만들어 저장한다([newRecordFor]). 판이나 기록을 만들다 실패하면 녹음 묶음이 멈춘 채 남아 [저장하기]를 다시 누를 수 있다.
     * 한 번 시작한 저장은 화면이 사라져도 끝까지 한다.
     */
    fun saveRerecord() {
        if (_uiState.value.isSaving) return
        val takeId = recorder.state.value
            .takeIf {
                it.phase == RecordingPhase.STOPPED && it.purpose == TakePurpose.RERECORD && it.sessionId == sessionId
            }
            ?.takeId
            ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val audio = recorder.commit(takeId)
                if (audio == null) {
                    _uiState.update { it.copy(isSaving = false, message = "녹음을 저장하지 못했어요. 다시 시도해 주세요.") }
                    return@withContext
                }
                runCatching {
                    val result = repository.addRecordingVersion(sessionId, audio)
                    if (result != AddVersionResult.ADDED) repository.createSession(newRecordFor(takeId, audio))
                    result
                }.onSuccess { result ->
                    // 판이나 새 기록이 녹음을 가리키게 됐으니 녹음 묶음을 지운다.
                    recorder.completeCommit(takeId)
                    _uiState.update {
                        when (result) {
                            AddVersionResult.ADDED -> it.copy(
                                isSaving = false,
                                checked = false,
                                sticker = StickerType.NONE,
                                note = "",
                                message = "녹음을 새로 올렸어요. 부모님 확인을 다시 기다려요."
                            )

                            AddVersionResult.ALREADY_REVIEWED -> it.copy(
                                isSaving = false,
                                message = "확인된 기록이라 새 기록으로 저장했어요"
                            )

                            AddVersionResult.NOT_FOUND -> it.copy(
                                isSaving = false,
                                message = "기록이 지워져서 새 기록으로 저장했어요"
                            )
                        }
                    }
                }.onFailure {
                    // 녹음 묶음은 멈춘 채 남는다. 다시 누르면 같은 녹음으로 저장한다.
                    _uiState.update {
                        it.copy(isSaving = false, message = "녹음을 올리지 못했어요. 다시 시도해 주세요.")
                    }
                }
            }
        }
    }

    /**
     * 확인됐거나 지워진 기록에 다시 녹음한 [audio]를 담을 오늘 새 기록. 제목·종류·아이는 그 기록의 것이고, 기록을 한 번도
     * 읽지 못했으면(앱을 다시 켠 뒤 이미 지워져 있었다) 녹음 묶음에 적어 둔 제목·종류와 지금 아이를 쓴다. 사진과 읽은 글은
     * 그 기록의 것이라 넣지 않는다.
     */
    private suspend fun newRecordFor(takeId: String, audio: SavedAudio): NewSession {
        val original = _uiState.value.session
        val draft = withContext(Dispatchers.IO) { recorder.takes.load(takeId)?.draft }
        val childId = original?.childId ?: repository.resolveActiveChild(settings.current().activeChildId)
        val title = (original?.title ?: draft?.title).orEmpty().ifBlank { UNTITLED }
        return NewSession(
            childId = childId,
            date = LocalDate.now().toDbDate(),
            category = original?.category ?: ReadingCategory.fromCode(draft?.category),
            title = title,
            audio = audio,
            photoNames = emptyList(),
            extractedText = null
        )
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        super.onCleared()
        // 녹음은 서비스가 하므로 여기서 멈추지 않는다.
        runCatching { player.release() }
        runCatching { previewPlayer.release() }
    }

    companion object {
        /** 확인됐거나 지워진 기록에 다시 녹음한 것을 새 기록으로 저장할 때 제목을 알 수 없으면 쓰는 제목. */
        private const val UNTITLED = "제목 없음"

        fun factory(
            repository: ReadingRepository,
            sessionId: String,
            appContext: Context,
            recorder: RecorderHub,
            settings: SettingsRepository
        ) = viewModelFactory {
            initializer { DetailViewModel(repository, sessionId, appContext, recorder, settings) }
        }
    }
}
