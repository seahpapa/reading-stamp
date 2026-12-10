package com.syntaxerror.readingstamp.ui.screens.home

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.model.NewSession
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.ReadingStats
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.ExtractedText
import com.syntaxerror.readingstamp.media.OcrProfile
import com.syntaxerror.readingstamp.media.OcrTextExtractor
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.media.recording.RecorderHub
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.RecordingUiState
import com.syntaxerror.readingstamp.media.recording.TakeDraft
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.ui.screens.home.TitleAutofill.TitleState
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/**
 * 오늘 읽기 초안: 무엇을 읽었나(종류·제목), 사진, 원어민 먼저 듣기 문장.
 *
 * 초안은 세 곳에 산다. 화면 상태, 화면이 다시 만들어지거나 앱이 뒤에서 죽어도 남는 [SavedStateHandle], 그리고 녹음하는 동안
 * 녹음 묶음([TakeDraft], 앱이 강제로 끝나도 남는다). 세 모양 사이를 오가는 규칙은 여기서만 정한다.
 *
 * [title]은 제목 칸과 그것을 사진의 제목 후보로 자동으로 넣었는지([TitleAutofill])다. 세 곳 모두 둘을 함께 남긴다.
 * [extracted]는 지금 사진을 지금 종류의 읽기 모드로 읽은 결과다. 사진이나 읽기 모드가 바뀌면 비우고 다시 읽는다.
 * 첫 문장은 사진에서 읽은 기사 제목일 수 있다([ExtractedText.withTitleSentence]). 제목 문장은 다른 문장처럼 고치고 뺄 수 있고,
 * 제목 칸과는 이어져 있지 않아 고치거나 빼도 칸을 바꾸지 않는다. 제목 칸을 사진에서 자동으로 맞추는 때는 읽은 결과가 들어올 때
 * ([withReading])와 사진이 하나도 남지 않아 자동으로 넣은 제목을 비울 때([withPhotos])뿐이다.
 */
data class HomeDraft(
    val category: ReadingCategory = ReadingCategory.BOOK,
    val title: TitleState = TitleState(),
    val photoNames: List<String> = emptyList(),
    val extracted: ExtractedText? = null
) {
    /** 아이가 아직 아무것도 넣지 않았다. 종류만 고른 것은 넣은 것으로 보지 않는다. */
    val isEmpty: Boolean get() = title.text.isBlank() && photoNames.isEmpty() && extracted == null

    /** 사진을 읽는 모드. 종류에서 정한다. */
    val profile: OcrProfile get() = OcrProfile.forCategory(category)

    /** 사진이 있는데 읽은 결과가 아직 없다. */
    val needsReading: Boolean get() = photoNames.isNotEmpty() && extracted == null

    /** 아이가 제목을 고쳤다(최근 제목 칩을 누른 것도). 그 뒤로는 제목 후보가 칸을 바꾸지 않는다. */
    fun withTitle(text: String): HomeDraft = copy(title = TitleAutofill.onUserEdit(title, text))

    /** 종류를 바꾼다. 읽기 모드가 바뀌면 앞 모드로 읽은 결과를 비운다(새 모드로 다시 읽는다). */
    fun withCategory(category: ReadingCategory): HomeDraft {
        val next = copy(category = category)
        return if (next.profile == profile) next else next.copy(extracted = null)
    }

    /**
     * 사진 목록을 [names]로 바꾼다(넣기·찍기·빼기). 읽은 결과는 앞 사진들의 것이라 비운다(다시 읽는다).
     * 사진이 하나도 남지 않으면 제목 후보도 없으므로 자동 제목을 비운다. 목록이 그대로면 아무것도 바꾸지 않는다.
     */
    fun withPhotos(names: List<String>): HomeDraft {
        if (names == photoNames) return this
        return copy(
            photoNames = names,
            extracted = null,
            title = if (names.isEmpty()) TitleAutofill.onCandidate(title, null) else title
        )
    }

    /** 다 읽은 결과를 넣고, 첫 사진의 제목 후보를 제목 칸에 맞춘다([TitleAutofill.onCandidate]). */
    fun withReading(result: ExtractedText): HomeDraft =
        copy(extracted = result, title = TitleAutofill.onCandidate(title, result.titleCandidate))

    /** 기록에 남길 원어민 문장: 아이가 고치고 뺀 뒤의 문장을 한 줄에 하나씩. */
    val extractedText: String? get() = extracted?.sentences?.joinToString("\n")?.takeIf { it.isNotBlank() }

    /**
     * [index]번 문장을 [text]로 고친다. 기록에는 한 줄에 한 문장이 남으므로 줄바꿈과 겹친 공백은 빈칸 하나로 줄인다.
     * 고친 글이 비었거나 없는 번호면 그대로 둔다.
     */
    fun withSentence(index: Int, text: String): HomeDraft {
        val cleaned = text.replace(WHITESPACE, " ").trim()
        if (cleaned.isEmpty()) return this
        return changeSentences(index) { sentences -> sentences.toMutableList().apply { set(index, cleaned) } }
    }

    /** [index]번 문장을 뺀다. 없는 번호면 그대로 둔다. */
    fun withoutSentence(index: Int): HomeDraft =
        changeSentences(index) { sentences -> sentences.filterIndexed { i, _ -> i != index } }

    private fun changeSentences(index: Int, change: (List<String>) -> List<String>): HomeDraft {
        val current = extracted ?: return this
        if (index !in current.sentences.indices) return this
        return copy(extracted = current.copy(sentences = change(current.sentences)))
    }

    fun toTakeDraft(): TakeDraft = TakeDraft(
        title = title.text,
        titleAuto = title.auto,
        category = category.code,
        photoNames = photoNames,
        extractedText = extractedText
    )

    fun writeTo(handle: SavedStateHandle) {
        handle[KEY_CATEGORY] = category.code
        handle[KEY_TITLE] = title.text
        handle[KEY_TITLE_AUTO] = title.auto
        handle[KEY_PHOTOS] = ArrayList(photoNames)
        if (extracted == null) {
            EXTRACTED_KEYS.forEach { handle.remove<Any>(it) }
        } else {
            handle[KEY_SENTENCES] = ArrayList(extracted.sentences)
            handle[KEY_SCANNED_PHOTOS] = extracted.scannedPhotos
            handle[KEY_SKIPPED_LINES] = extracted.skippedLines
        }
    }

    companion object {
        private const val KEY_CATEGORY = "draft.category"
        private const val KEY_TITLE = "draft.title"
        private const val KEY_TITLE_AUTO = "draft.titleAuto"
        private const val KEY_PHOTOS = "draft.photos"
        private const val KEY_SENTENCES = "draft.sentences"
        private const val KEY_SCANNED_PHOTOS = "draft.scannedPhotos"
        private const val KEY_SKIPPED_LINES = "draft.skippedLines"
        private val EXTRACTED_KEYS = listOf(KEY_SENTENCES, KEY_SCANNED_PHOTOS, KEY_SKIPPED_LINES)
        private val WHITESPACE = Regex("\\s+")

        /** [writeTo]로 남긴 초안. 남긴 것이 없으면 빈 초안이다. */
        fun readFrom(handle: SavedStateHandle): HomeDraft = HomeDraft(
            category = handle.get<String>(KEY_CATEGORY)?.let(ReadingCategory::fromCode) ?: ReadingCategory.BOOK,
            title = TitleState(handle.get<String>(KEY_TITLE).orEmpty(), auto = handle.get<Boolean>(KEY_TITLE_AUTO) ?: false),
            photoNames = handle.get<List<String>>(KEY_PHOTOS)?.toList().orEmpty(),
            extracted = handle.get<List<String>>(KEY_SENTENCES)?.let { sentences ->
                ExtractedText(
                    sentences = sentences.toList(),
                    scannedPhotos = handle.get<Int>(KEY_SCANNED_PHOTOS) ?: 0,
                    skippedLines = handle.get<Int>(KEY_SKIPPED_LINES) ?: 0
                )
            }
        )

        /** 녹음 묶음에 남은 초안. 원어민 문장은 한 줄에 하나씩이다([extractedText]). 다시 나누지 않는다. */
        fun fromTake(draft: TakeDraft): HomeDraft = HomeDraft(
            category = ReadingCategory.fromCode(draft.category),
            title = TitleState(draft.title, auto = draft.titleAuto),
            photoNames = draft.photoNames,
            extracted = draft.extractedText?.takeIf { it.isNotBlank() }?.let { text ->
                ExtractedText(
                    sentences = text.lines().map { it.trim() }.filter { it.isNotEmpty() },
                    scannedPhotos = draft.photoNames.size,
                    skippedLines = 0
                )
            }
        )
    }
}

data class HomeUiState(
    /** 지금 아이. 아직 정해지지 않았으면 null. */
    val childId: String? = null,
    val profileName: String = "우리 아이",
    val dailyGoalMin: Int = 10,
    val stats: ReadingStats = ReadingStats(),
    val todaySessions: List<ReadingSession> = emptyList(),
    val recentTitles: List<String> = emptyList(),
    val draft: HomeDraft = HomeDraft(),
    /** 사진의 글자를 읽는 중이다. 사진을 넣거나 빼거나 읽기 모드가 바뀐 그 자리에서 뒤에서 읽기 시작한다. */
    val isExtracting: Boolean = false,
    val voiceLocale: String = "en-US",
    val speechRate: Float = 0.85f,
    /** 녹음을 저장하는 중이다. */
    val saving: Boolean = false,
    /** 방금 저장해 별점을 기다리는 기록. 없으면 null. */
    val justSavedId: String? = null,
    val message: String? = null
) {
    val category: ReadingCategory get() = draft.category
    val title: String get() = draft.title.text
    val photoNames: List<String> get() = draft.photoNames
    val extracted: ExtractedText? get() = draft.extracted
    val hasPhotos: Boolean get() = photoNames.isNotEmpty()
    val titleReady: Boolean get() = title.isNotBlank()
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: ReadingRepository,
    private val settingsRepository: SettingsRepository,
    private val files: FileStore,
    private val appContext: Context,
    private val ocr: OcrTextExtractor,
    private val recorder: RecorderHub,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(draft = HomeDraft.readFrom(savedState)))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /** 앱에 하나뿐인 녹음의 상태. 녹음은 서비스가 하므로 이 화면이 사라져도 이어진다. */
    val recording: StateFlow<RecordingUiState> = recorder.state

    // 화면 회전·탭 이동에도 재생/TTS 자원이 새지 않도록 ViewModel이 소유한다.
    val previewPlayer: AudioPlayerManager = AudioPlayerManager(appContext)
    val tts: TtsNarrator = TtsNarrator(appContext)

    // 아래 상태는 init보다 앞에 둔다. viewModelScope는 화면 스레드에서 곧바로(Main.immediate) 돌기 시작해서 init이 띄운 수집이
    // 이 값들을 먼저 쓸 수 있는데, init 뒤에 적은 값은 init이 끝난 다음에 처음 값으로 다시 덮이기 때문이다.

    // 이 화면이 녹음을 시작했고(허브가 그 시작을 받았고) 그 녹음 묶음을 아직 맞추지 않았다. 묶음이 나타나거나 시작이
    // 실패하면 지운다. 허브가 받지 않은 시작(되살린 녹음을 여는 중 등)으로는 켜지 않는다. 켜면 다음에 나타나는 남의 녹음
    // 묶음을 이 화면의 것으로 보고 화면의 초안으로 덮는다.
    private var startedHere = false

    // 초안을 맞춘 오늘 읽기 녹음 묶음.
    private var attachedTakeId: String? = null

    // 글자 읽기 작업과 그 대상(사진·읽기 모드). 대상이 바뀌면 앞 작업을 취소한다. 읽다가 실패한 대상도 남겨 저절로 다시 읽지 않는다.
    private var reading: Job? = null
    private var readingKey: ReadingKey? = null

    init {
        // 활성 프로필 결정
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                repository.observeChildren()
            ) { settings, children -> settings to children }
                .collect { (settings, children) ->
                    val active = children.firstOrNull { it.id == settings.activeChildId }
                    if (active == null) {
                        // 지금 아이가 아직 없다(앱을 켤 때 정한다). 같은 규칙(기록이 가장 최근인 아이)으로 정해 두면 설정이
                        // 바뀌어 여기로 다시 온다. 첫 아이를 고르면 1.2에서 다른 기기 백업으로 먼저 만든 아이가 될 수 있다.
                        if (children.isNotEmpty()) {
                            settingsRepository.setActiveChild(repository.resolveActiveChild(settings.activeChildId))
                        }
                        return@collect
                    }
                    _uiState.update {
                        it.copy(
                            childId = active.id,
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
                .map { it.childId }
                .distinctUntilChanged()
                .flatMapLatest { childId ->
                    if (childId == null) flowOf(emptyList())
                    else repository.observeSessions(childId)
                }
                .collect { sessions ->
                    applySessions(sessions)
                }
        }

        // 최근 책 제목
        viewModelScope.launch {
            _uiState
                .map { it.childId }
                .distinctUntilChanged()
                .flatMapLatest { childId ->
                    if (childId == null) flowOf(emptyList())
                    else repository.observeRecentTitles(childId, 8)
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

        // 오늘 읽기 녹음 묶음이 생기면 초안을 맞춘다.
        viewModelScope.launch {
            recorder.state.collect { state -> onRecordingState(state) }
        }

        // 사진은 있는데 읽은 결과가 없으면(읽는 사이 앱이 뒤에서 죽었다) 다시 읽는다.
        syncReading()
    }

    private fun applySessions(sessions: List<ReadingSession>) {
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

    // ------------------------------------------------------------- 초안

    /**
     * 상태를 바꾸고 바뀐 초안을 남긴다. 초안을 바꾸는 길은 모두 이것을 지난다(화면 스레드에서 부른다).
     * SavedStateHandle에 적고, 오늘 읽기 녹음 중이면 녹음 묶음에도 적는다([toTake]가 false면 묶음에는 적지 않는다).
     * 사진이나 읽기 모드가 바뀌었으면 글자 읽기도 맞춘다.
     */
    private fun updateDraft(toTake: Boolean = true, change: (HomeUiState) -> HomeUiState) {
        val next = _uiState.updateAndGet(change)
        next.draft.writeTo(savedState)
        if (toTake && recorder.state.value.ownsNewSession()) recorder.updateDraft(next.draft.toTakeDraft())
        syncReading()
    }

    private fun HomeUiState.withDraft(change: (HomeDraft) -> HomeDraft): HomeUiState = copy(draft = change(draft))

    private suspend fun onRecordingState(state: RecordingUiState) {
        val takeId = state.takeId?.takeIf { state.ownsNewSession() }
        if (takeId == null) {
            if (state.phase == RecordingPhase.IDLE) {
                attachedTakeId = null
                // 시작이 실패했다. 다음에 나타나는 묶음은 이 화면이 시작한 것이 아니다.
                if (state.error != null) startedHere = false
            }
            return
        }
        if (takeId == attachedTakeId) return
        attachedTakeId = takeId
        val mine = startedHere
        startedHere = false
        attachDraft(takeId, mine)
    }

    /**
     * 오늘 읽기 녹음 묶음이 나타났다.
     * - 이 화면이 시작한 녹음이면 지금 초안을 묶음에 적는다(시작하는 사이에 고친 것까지 남게).
     * - 아니면(앱이 죽은 뒤 되살린 녹음, 부모 화면에 다녀온 사이 새로 만든 화면) 묶음의 초안(그 녹음의 제목·사진·문장)을
     *   화면에 놓는다. 화면에 있던 다른 초안이 그 녹음의 초안을 덮어 다른 제목·사진으로 저장되는 일이 없게 한다.
     */
    private suspend fun attachDraft(takeId: String, startedHere: Boolean) {
        if (startedHere) {
            recorder.updateDraft(_uiState.value.draft.toTakeDraft())
            return
        }
        val saved = withContext(Dispatchers.IO) { recorder.takes.load(takeId) }?.draft ?: return
        if (attachedTakeId == takeId) updateDraft { it.copy(draft = HomeDraft.fromTake(saved)) }
    }

    /** 종류를 고른다. 읽기 모드(신문/책)가 바뀌면 사진을 그 모드로 다시 읽는다. */
    fun selectCategory(category: ReadingCategory) {
        updateDraft { state -> state.withDraft { it.withCategory(category) } }
    }

    /** 아이가 제목 칸을 고쳤다. 그 뒤로는 사진의 제목 후보가 칸을 바꾸지 않는다. */
    fun updateTitle(title: String) {
        updateDraft { state -> state.withDraft { it.withTitle(title) } }
    }

    /** 최근 제목 칩을 눌렀다. 아이가 고른 제목이라 친 것과 같다. */
    fun useRecentTitle(title: String) {
        updateDraft { state -> state.withDraft { it.withTitle(title) } }
    }

    /**
     * 시스템 카메라가 찍은 사진을 받을 임시 파일. 카메라 앱에 다녀오는 사이 화면이 다시 만들어지거나 앱이 뒤에서 죽어도
     * 잃지 않게 경로를 SavedStateHandle에 남긴다.
     */
    fun newCameraTarget(): File {
        val temp = files.newCameraTempFile()
        runCatching { temp.createNewFile() }
        savedState[KEY_CAMERA_TEMP] = temp.absolutePath
        return temp
    }

    /**
     * 카메라가 돌아왔다. 찍었으면 사진으로 넣고(원본은 이 기기에 두고 줄인 사진을 만든다), 아니면 임시 파일을 지운다.
     * 사진으로 읽을 수 없어 넣지 못하면 다시 찍어 달라고 알린다.
     */
    fun onCameraResult(saved: Boolean) {
        val path = savedState.get<String>(KEY_CAMERA_TEMP) ?: return
        savedState.remove<String>(KEY_CAMERA_TEMP)
        val temp = File(path)
        if (!saved) {
            temp.delete()
            return
        }
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { files.commitCameraPhoto(temp) }
            if (name == null) {
                _uiState.update { it.copy(message = "사진을 저장하지 못했어요. 다시 찍어 주세요.") }
                return@launch
            }
            if (_uiState.value.photoNames.size >= MAX_PHOTOS) {
                withContext(Dispatchers.IO) { repository.deleteDraftPhoto(name) }
                _uiState.update { it.copy(message = "사진은 최대 ${MAX_PHOTOS}장까지 등록할 수 있어요.") }
            } else {
                updateDraft { state -> state.copy(message = null).withDraft { it.withPhotos(it.photoNames + name) } }
            }
        }
    }

    fun addPhotosFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val room = MAX_PHOTOS - _uiState.value.photoNames.size
            val added = withContext(Dispatchers.IO) {
                uris.take(room.coerceAtLeast(0)).mapNotNull { files.importPhoto(it) }
            }
            updateDraft { state ->
                state.copy(message = if (added.isEmpty()) "사진을 불러오지 못했어요." else null).withDraft {
                    it.withPhotos((it.photoNames + added).take(MAX_PHOTOS))
                }
            }
        }
    }

    /** 초안에서 사진을 뺀다. 그 사진의 줄인 사진과 원본을 지우되, 저장된 기록이 같은 사진을 쓰면 남긴다. */
    fun removePhoto(name: String) {
        updateDraft { state -> state.withDraft { it.withPhotos(it.photoNames - name) } }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.deleteDraftPhoto(name) }
        }
    }

    // ------------------------------------------------------------- 글자 읽기(OCR)

    /** 글자 읽기의 대상: 사진(순서대로)과 읽기 모드. */
    private data class ReadingKey(val photoNames: List<String>, val profile: OcrProfile)

    /**
     * 글자 읽기를 초안에 맞춘다. 초안이 바뀔 때마다 부른다([updateDraft]).
     * - 읽을 것이 없으면(사진이 없거나, 지금 사진·모드로 읽은 결과가 있다) 읽던 작업을 멈춘다. 같은 사진을 두 번 읽지 않는다.
     * - 같은 사진·모드를 읽고 있거나 읽다가 실패했으면 그대로 둔다. 실패한 것은 원어민 듣기를 열 때 다시 읽는다.
     * - 아니면 앞 작업을 취소하고 뒤에서 새로 읽는다. 사진을 넣거나 찍거나 뺀 그 자리, 종류를 바꾼 그 자리에서 시작한다.
     */
    private fun syncReading() {
        val draft = _uiState.value.draft
        val key = if (draft.needsReading) ReadingKey(draft.photoNames, draft.profile) else null
        if (key == readingKey) return
        reading?.cancel()
        reading = null
        readingKey = key
        _uiState.update { it.copy(isExtracting = key != null) }
        if (key != null) reading = viewModelScope.launch { read(key) }
    }

    /**
     * [key]의 사진을 읽는다. 파일 찾기와 글자 인식은 뒤의 스레드에서 한다. 다 읽으면 결과를 초안에 넣고 첫 사진의 제목 후보를
     * 제목 칸에 맞춘다([HomeDraft.withReading]). 사진이나 모드가 바뀌어 취소되면 아무것도 바꾸지 않는다.
     */
    private suspend fun read(key: ReadingKey) {
        // 글자는 줄이기 전의 원본에서 읽는다. 원본이 없으면(지웠거나 처음부터 없는 사진) 줄인 사진에서 읽는다.
        val photoFiles = withContext(Dispatchers.IO) {
            key.photoNames.mapNotNull { name -> files.findOriginal(name) ?: files.resolvePhoto(name) }
        }
        val result = if (photoFiles.isEmpty()) {
            null
        } else {
            try {
                ocr.extract(photoFiles, key.profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        reading = null
        if (result == null) {
            // 읽은 대상(readingKey)은 남긴다. 실패한 사진을 초안이 바뀔 때마다 다시 읽지 않는다.
            _uiState.update {
                it.copy(
                    isExtracting = false,
                    message = if (photoFiles.isEmpty()) "사진 파일을 찾을 수 없어요." else "본문을 읽지 못했어요. 사진을 다시 찍어 주세요."
                )
            }
            return
        }
        updateDraft { state -> state.copy(isExtracting = false).withDraft { it.withReading(result) } }
    }

    /**
     * 원어민 듣기를 열었다. 사진을 넣은 그 자리에서 읽기 시작했으므로 보통은 할 일이 없다(읽는 중이면 시트가 기다리는 표시를
     * 보인다). 앞서 읽지 못했으면 다시 읽는다.
     */
    fun extractTextIfNeeded() {
        if (reading?.isActive == true) return
        readingKey = null
        syncReading()
    }

    /** [다시 읽기]: 지금 사진을 처음부터 다시 읽는다. 고치거나 뺀 문장은 새로 읽은 문장으로 바뀐다. */
    fun extractText() {
        if (reading?.isActive == true || !_uiState.value.hasPhotos) return
        readingKey = null
        updateDraft { state -> state.withDraft { it.copy(extracted = null) } }
    }

    /** 원어민 듣기의 [index]번 문장을 고친다. 고친 문장은 초안에 남아 시트를 닫아도, 녹음해 저장해도 그대로다. */
    fun editSentence(index: Int, text: String) {
        updateDraft { state -> state.withDraft { it.withSentence(index, text) } }
    }

    /** 원어민 듣기의 [index]번 문장을 뺀다. 뺀 문장은 듣기에도, 기록에도 남지 않는다. */
    fun removeSentence(index: Int) {
        updateDraft { state -> state.withDraft { it.withoutSentence(index) } }
    }

    // ------------------------------------------------------------- 녹음

    /** 오늘 읽기 녹음을 시작한다. 마이크 권한은 화면이 먼저 받는다. 허브가 시작을 받았을 때만 이 화면의 녹음으로 친다. */
    fun startRecording() {
        previewPlayer.stop()
        tts.stop()
        if (recorder.start(TakePurpose.NEW_SESSION, sessionId = null, draft = _uiState.value.draft.toTakeDraft())) {
            startedHere = true
        }
    }

    /** 멈춘 녹음을 버리고 곧바로 새로 녹음한다. */
    fun retakeRecording() {
        ownTakeId()?.let(recorder::discard)
        startRecording()
    }

    /** 멈춘 녹음을 버린다. 초안(제목·사진)은 그대로 둔다. */
    fun discardRecording() {
        previewPlayer.stop()
        ownTakeId()?.let(recorder::discard)
    }

    // 허브가 쥔 오늘 읽기 녹음 묶음. 허브가 다른 녹음(다시 녹음)을 쥐고 있거나 녹음이 없으면 null이다.
    private fun ownTakeId(): String? = recorder.state.value.takeIf { it.ownsNewSession() }?.takeId

    /**
     * 멈춘 녹음을 오늘 기록으로 저장한다. 제목이 비어 있으면 저장하지 않는다.
     * 저장은 두 단계다. 허브가 녹음을 보관 폴더에 두고 녹음 묶음에 그 이름을 적으면([RecorderHub.commit]) 기록을 만들고,
     * 기록이 그 녹음을 가리킨 뒤에야 녹음 묶음을 지운다([RecorderHub.completeCommit]). 그래서 어느 틈에 앱이 죽어도 녹음은
     * 묶음이나 기록 어느 한쪽이 가리킨다. 기록을 만들지 못하면 녹음 묶음이 멈춘 채 남아 [저장하기]를 다시 누를 수 있다.
     * 그다음은 기존 도장·별점 흐름이다. 한 번 시작한 저장은 화면이 사라져도 끝까지 한다.
     */
    fun saveRecording() {
        val state = _uiState.value
        if (state.saving) return
        val takeId = recorder.state.value
            .takeIf { it.phase == RecordingPhase.STOPPED && it.purpose == TakePurpose.NEW_SESSION }
            ?.takeId
            ?: return
        val title = state.title.trim()
        if (title.isEmpty()) {
            _uiState.update { it.copy(message = "책 제목을 먼저 입력해 주세요.") }
            return
        }
        val childId = state.childId
        if (childId == null) {
            _uiState.update { it.copy(message = "프로필을 준비하는 중이에요. 잠시 후 다시 시도해 주세요.") }
            return
        }
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val audio = recorder.commit(takeId)
                if (audio == null) {
                    _uiState.update { it.copy(saving = false, message = "녹음을 저장하지 못했어요. 다시 시도해 주세요.") }
                    return@withContext
                }
                val draft = state.draft
                runCatching {
                    repository.createSession(
                        NewSession(
                            childId = childId,
                            date = LocalDate.now().toDbDate(),
                            category = draft.category,
                            title = title,
                            audio = audio,
                            photoNames = draft.photoNames,
                            extractedText = draft.extractedText
                        )
                    )
                }.onSuccess { id ->
                    // 기록이 녹음을 가리키게 됐으니 녹음 묶음을 지운다.
                    recorder.completeCommit(takeId)
                    _uiState.update { it.copy(saving = false, justSavedId = id) }
                }.onFailure {
                    // 녹음 묶음은 멈춘 채 남는다. 다시 누르면 같은 녹음으로 기록을 만든다.
                    _uiState.update { it.copy(saving = false, message = "저장에 실패했어요. 다시 시도해 주세요.") }
                }
            }
        }
    }

    /**
     * 출석 도장 팝업에서 아이가 고른 별점을 저장하고 입력 폼을 비운다(종류는 남긴다).
     * 비우는 것은 방금 저장한 기록의 초안이다. 팝업이 떠 있는 사이 다른 오늘 읽기 녹음 묶음(되살린 녹음 등)이 붙었으면 화면의
     * 초안은 그 녹음의 것이므로 그대로 둔다. 비운 초안은 녹음 묶음에 적지 않는다(어느 녹음의 초안도 아니다).
     */
    fun completeSave(rating: Int) {
        val id = _uiState.value.justSavedId
        viewModelScope.launch {
            if (id != null && rating in 1..3) {
                repository.updateSelfRating(id, rating)
            }
            val takeAttached = attachedTakeId != null || recorder.state.value.ownsNewSession()
            if (takeAttached) {
                _uiState.update { it.copy(justSavedId = null, message = SAVED_MESSAGE) }
            } else {
                updateDraft(toTake = false) { state ->
                    state.copy(justSavedId = null, message = SAVED_MESSAGE).withDraft { HomeDraft(category = it.category) }
                }
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        super.onCleared()
        // 녹음은 서비스가 하므로 여기서 멈추지 않는다.
        runCatching { previewPlayer.release() }
        runCatching { tts.shutdown() }
        runCatching { ocr.close() }
    }

    companion object {
        const val MAX_PHOTOS = 3
        private const val KEY_CAMERA_TEMP = "camera.temp"
        private const val SAVED_MESSAGE = "오늘의 리딩을 저장했어요. 부모님 확인을 기다려요."

        fun factory(
            repository: ReadingRepository,
            settingsRepository: SettingsRepository,
            files: FileStore,
            appContext: Context,
            ocr: OcrTextExtractor,
            recorder: RecorderHub
        ) = viewModelFactory {
            initializer {
                HomeViewModel(
                    repository = repository,
                    settingsRepository = settingsRepository,
                    files = files,
                    appContext = appContext,
                    ocr = ocr,
                    recorder = recorder,
                    savedState = createSavedStateHandle()
                )
            }
        }
    }
}

/** 오늘 읽기(새 기록) 녹음 묶음이 녹음 중이거나 멈춰 저장을 기다린다. */
private fun RecordingUiState.ownsNewSession(): Boolean =
    phase != RecordingPhase.IDLE && purpose == TakePurpose.NEW_SESSION
