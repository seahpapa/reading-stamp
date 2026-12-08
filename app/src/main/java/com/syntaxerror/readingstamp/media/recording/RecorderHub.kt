package com.syntaxerror.readingstamp.media.recording

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.syntaxerror.readingstamp.data.model.SavedAudio
import com.syntaxerror.readingstamp.util.FileStore
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 앱에 하나뿐인 [RecorderHub]를 들고 있는 것(앱의 Application). 녹음 서비스가 이것으로 허브를 찾는다. */
interface RecorderHubOwner {
    val recorder: RecorderHub
}

/**
 * 앱에 하나뿐인 녹음 창구(ReadingStampApp.recorder). 화면은 이것만 보고, 실제 녹음은 [RecordingService]가 한다.
 *
 * - 상태([state])는 앱 전체에 하나라서 화면이 돌아가거나 탭을 옮겨도 그대로다. 오늘 읽기와 상세 화면이 같은 상태를 본다.
 * - 녹음 중(RECORDING·PAUSED)에는 서비스가 녹음 묶음을 맡는다. 화면의 시작·일시정지·이어서·멈춤·버리기는 서비스에 보내는
 *   부탁이고, 결과는 서비스가 [dispatch]로 알린다. 멈춘 뒤(STOPPED)와 녹음이 없을 때(IDLE)의 묶음 일(열기·저장·버리기)은
 *   여기서 한다.
 * - 디스크 일은 뒤의 일꾼 스레드 하나에서 차례로 한다. 녹음 묶음은 [takes] 하나를 서비스와 함께 쓴다.
 * - 앱이 죽은 뒤 남은 녹음 묶음은 [recoverable]로 알린다. 녹음이 없을 때(IDLE)만 차고, 시작이나 저장을 기다리는 동안은 비어
 *   있다. 그래서 막 만든 묶음이 '저장 안 된 녹음'으로 잠깐 보이는 일이 없다.
 * - 저장은 두 단계다(Ruling R28). [commit]이 녹음을 녹음 보관 폴더에 두고 그 이름을 묶음에 적으면(묶음은 남는다), 화면이
 *   기록 행을 만들고, 그다음 [completeCommit]이 묶음을 지운다. 그래서 어느 틈에 앱이 죽어도 녹음은 묶음이나 기록 어느
 *   한쪽이 가리킨다. 기록 행까지 만들고 묶음을 지우기 전에 앱이 죽은 묶음은, 다시 켤 때 묻지 않고 지운다(같은 기록이 두 번
 *   생기지 않게). 그것을 알려고 [liveAudioNames](지워지지 않은 녹음 판이 가리키는 녹음 파일 이름)를 묻는다.
 * - 화면은 버리기·저장에 자기 녹음 묶음의 id를 준다. 허브가 다른 녹음을 쥐고 있으면 아무것도 하지 않는다(Ruling R29).
 *
 * 녹음을 저절로 지우지 않는다. 지우는 것은 아이가 저장(기록을 만든 뒤)하거나 버렸을 때, 그리고 소리가 하나도 없을 때뿐이다.
 */
class RecorderHub(
    context: Context,
    val takes: TakeStore,
    private val liveAudioNames: suspend () -> Set<String>
) {

    private val appContext = context.applicationContext
    private val files = FileStore(appContext)

    private val _state = MutableStateFlow(RecordingUiState())
    val state: StateFlow<RecordingUiState> = _state.asStateFlow()

    private val _recoverable = MutableStateFlow<List<Take>>(emptyList())

    /** 되살릴 녹음 묶음(만든 순서). 녹음이 없을 때(IDLE)만 차고, 디스크는 뒤에서 읽는다. */
    val recoverable: StateFlow<List<Take>> = _recoverable.asStateFlow()

    // 디스크 일을 차례로 하는 일꾼 하나. 앱과 함께 산다.
    private val workerDispatcher = Executors.newSingleThreadExecutor { task ->
        Thread(task, "recorder-hub").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val worker = CoroutineScope(SupervisorJob() + workerDispatcher)

    private val lock = Any()

    // 시작·열기·저장처럼 서비스나 일꾼의 결과를 기다리는 일이 있다. 그동안은 다른 일을 받지 않고 되살릴 묶음도 보이지 않는다.
    private var busy = false

    init {
        refreshRecoverable()
    }

    // ---------------------------------------------------------------- 녹음

    /**
     * 새 녹음 묶음을 만들고 녹음을 시작한다. 녹음이 없고 기다리는 일도 없을 때(IDLE)만 받는다. 받았으면 true이고 결과는
     * [state]로 온다(시작이나 실패). 받지 않았으면(다른 녹음이 있거나, 되살린 녹음을 여는 중이거나, 앞 시작을 기다리는 중)
     * 아무것도 하지 않고 false다. 화면은 이 답으로 다음에 나타나는 녹음 묶음이 자기가 시작한 것인지 정한다.
     */
    fun start(purpose: TakePurpose, sessionId: String?, draft: TakeDraft): Boolean {
        if (!claim()) return false
        worker.launch {
            if (!hasMicPermission()) return@launch finish(RecordingEvent.Failed(MESSAGE_MIC_PERMISSION))
            val take = runCatching { takes.create(purpose, sessionId, draft) }.getOrNull()
                ?: return@launch finish(RecordingEvent.Failed(MESSAGE_START_FAILED))
            if (!launchService(take.id)) {
                runCatching { takes.delete(take.id) }
                finish(RecordingEvent.Failed(MESSAGE_START_FAILED))
            }
            // 서비스를 띄웠으면 서비스가 Started나 Failed를 알린다.
        }
        return true
    }

    fun pause() {
        pauseIfRecording()
    }

    /**
     * 녹음 중(RECORDING)이면 일시정지를 서비스에 부탁하고 true다. 아니면(일시정지·미리 듣기·녹음 없음) 아무것도 하지 않고 false.
     * 원어민 읽기(TTS)는 오디오 포커스를 잡지 않아 그 소리가 아이 녹음에 들어가므로, 읽기 전에 부른다. 아이는 늘 쓰던
     * [이어서]로 잇는다.
     */
    fun pauseIfRecording(): Boolean {
        if (_state.value.phase != RecordingPhase.RECORDING) return false
        sendToService(RecordingService.ACTION_PAUSE)
        return true
    }

    fun resume() {
        if (_state.value.phase == RecordingPhase.PAUSED) sendToService(RecordingService.ACTION_RESUME)
    }

    /** 녹음을 끝내고 조각을 이어 미리 듣기 상태(STOPPED)로 간다. */
    fun stop() {
        val phase = _state.value.phase
        if (phase == RecordingPhase.RECORDING || phase == RecordingPhase.PAUSED) {
            sendToService(RecordingService.ACTION_STOP)
        }
    }

    /**
     * 부른 화면의 녹음 묶음 [takeId]를 버린다(묶음째 지운다). 허브가 쥔 녹음이 [takeId]가 아니면(다른 화면의 녹음) 아무것도
     * 하지 않는다. 멈춘 뒤(STOPPED)라면 화면은 바로 처음 상태가 되고 지우기는 뒤에서 하므로, 곧바로 [start]해 다시 녹음할
     * 수 있다. 저장하려고 녹음 보관 폴더에 둔 녹음이 있으면 그 파일은 여기서 지우지 않는다(기록이 가리키는지 모르니, 아무것도
     * 가리키지 않으면 고아 파일 정리가 지운다).
     */
    fun discard(takeId: String) {
        val current = _state.value
        if (current.takeId != takeId) return
        when (current.phase) {
            RecordingPhase.RECORDING, RecordingPhase.PAUSED ->
                sendToService(RecordingService.ACTION_DISCARD, takeId)

            RecordingPhase.STOPPED -> {
                synchronized(lock) {
                    if (busy || _state.value.takeId != takeId) return
                    apply(RecordingEvent.Cleared)
                }
                worker.launch { runCatching { takes.delete(takeId) } }
                refreshRecoverable()
            }

            RecordingPhase.IDLE -> Unit
        }
    }

    /** 녹음하는 동안 바뀐 초안을 지금 녹음 묶음에 적는다. 앱이 죽어도 제목·사진·본문이 녹음과 함께 남는다. */
    fun updateDraft(draft: TakeDraft) {
        val takeId = _state.value.takeId ?: return
        worker.launch { runCatching { takes.update(takeId) { it.copy(draft = draft) } } }
    }

    /**
     * 저장 1단계. 미리 듣던 녹음 묶음 [takeId](STOPPED)의 take.aac를 녹음 보관 폴더의 새 이름(`reading_<ms>.aac`)으로 복사해
     * 두고, 그 이름을 묶음에 적는다([Take.committedAudio]). 크기·SHA-256·길이를 채워 돌려준다. **묶음과 상태(STOPPED)는
     * 그대로다.** 부른 화면은 이것으로 기록 행을 만든 뒤 [completeCommit]을 부른다. 기록을 만들지 못하면 그냥 두면 되고,
     * 다시 부르면 이미 둔 같은 녹음을 다시 돌려준다(두 번 복사하지 않는다).
     *
     * 허브가 쥔 녹음이 [takeId]가 아니거나, 저장할 소리가 없거나, 두지 못하면 null이다. 부른 쪽이 취소돼도 끝까지 한다.
     */
    suspend fun commit(takeId: String): SavedAudio? {
        val preview = synchronized(lock) {
            val state = _state.value
            if (state.phase != RecordingPhase.STOPPED || state.takeId != takeId || busy) return null
            busy = true
            state.previewFile
        }
        val saved = if (preview == null) {
            null
        } else {
            withContext(NonCancellable + workerDispatcher) {
                runCatching { placeInAudio(takeId, preview) }.getOrNull()
            }
        }
        synchronized(lock) { busy = false }
        return saved
    }

    /**
     * 저장 2단계. 화면이 [commit]의 녹음으로 기록 행을 만든 뒤 부른다. 녹음 묶음 [takeId]를 지우고, 허브가 그 묶음을 쥐고
     * 있었으면 처음 상태(IDLE)가 된다. 둔 녹음 파일은 이제 기록이 가리키므로 남는다.
     */
    fun completeCommit(takeId: String) {
        synchronized(lock) {
            if (_state.value.takeId == takeId) apply(RecordingEvent.Cleared)
        }
        worker.launch { runCatching { takes.delete(takeId) } }
        refreshRecoverable()
    }

    // ---------------------------------------------------------------- 되살리기

    /** 녹음이 없을 때(IDLE) 디스크에 남은 녹음 묶음(만든 순서). 녹음 중이거나 기다리는 일이 있으면 빈 목록이다. 디스크를 읽는다. */
    fun recoverableTakes(): List<Take> {
        synchronized(lock) {
            if (_state.value.phase != RecordingPhase.IDLE || busy) return emptyList()
        }
        return takes.all()
    }

    /** 남은 녹음 묶음에 새 조각을 열어 이어서 녹음한다. */
    fun resumeRecovered(takeId: String) {
        if (!claim()) return
        worker.launch {
            if (takes.load(takeId) == null) return@launch finish(RecordingEvent.Failed(MESSAGE_NOT_FOUND))
            if (!hasMicPermission()) return@launch finish(RecordingEvent.Failed(MESSAGE_MIC_PERMISSION))
            if (!launchService(takeId)) finish(RecordingEvent.Failed(MESSAGE_START_FAILED))
        }
    }

    /** 남은 녹음 묶음의 조각을 이어 미리 듣기 상태(STOPPED)로 연다. 소리가 하나도 없으면 지운다. */
    fun openRecovered(takeId: String) {
        if (!claim()) return
        worker.launch {
            val take = takes.load(takeId) ?: return@launch finish(RecordingEvent.Failed(MESSAGE_NOT_FOUND))
            val merged = runCatching { takes.finalize(take) }.getOrNull()
                ?: return@launch finish(RecordingEvent.Failed(MESSAGE_OPEN_FAILED))
            val scan = AdtsAudio.scan(merged)
            if (scan.frames == 0) {
                runCatching { takes.delete(takeId) }
                return@launch finish(RecordingEvent.Failed(MESSAGE_TOO_SHORT))
            }
            finish(
                RecordingEvent.Started(take.id, take.purpose, take.sessionId, baseMs = AdtsAudio.durationMs(scan)),
                RecordingEvent.Stopped(merged)
            )
        }
    }

    /** 남은 녹음 묶음을 지운다. 지금 녹음 중인 묶음은 이 길로 지우지 않는다. */
    fun discardRecovered(takeId: String) {
        synchronized(lock) {
            if (busy || _state.value.takeId == takeId) return
            _recoverable.update { list -> list.filterNot { it.id == takeId } }
        }
        worker.launch { runCatching { takes.delete(takeId) } }
        refreshRecoverable()
    }

    // ---------------------------------------------------------------- 서비스가 부른다

    /** 녹음 서비스가 알린 일을 상태에 반영한다. 여럿이면 한 번에 반영한다(중간 상태를 내보내지 않는다). 화면은 부르지 않는다. */
    fun dispatch(vararg events: RecordingEvent) {
        synchronized(lock) {
            if (events.any { it.endsWaiting() }) busy = false
            _state.update { state -> events.fold(state) { current, event -> RecordingReducer.reduce(current, event) } }
            if (_state.value.phase != RecordingPhase.IDLE) _recoverable.value = emptyList()
        }
        if (_state.value.phase == RecordingPhase.IDLE) refreshRecoverable()
    }

    // ---------------------------------------------------------------- 내부

    // 녹음이 없고 기다리는 일도 없을 때만 새 일을 받는다. 받으면 되살릴 묶음 목록을 바로 비우고, 지난 실패 안내도 지운다
    // (그래서 같은 실패가 또 와도 화면은 새 상태로 받는다).
    private fun claim(): Boolean = synchronized(lock) {
        if (_state.value.phase != RecordingPhase.IDLE || busy) return false
        busy = true
        _recoverable.value = emptyList()
        _state.value = RecordingUiState()
        true
    }

    // 기다리던 일을 끝내고 결과를 한 번에 반영한다(여럿이면 중간 상태를 내보내지 않는다).
    private fun finish(vararg events: RecordingEvent) {
        synchronized(lock) {
            busy = false
            _state.update { state -> events.fold(state) { current, event -> RecordingReducer.reduce(current, event) } }
            if (_state.value.phase != RecordingPhase.IDLE) _recoverable.value = emptyList()
        }
        if (_state.value.phase == RecordingPhase.IDLE) refreshRecoverable()
    }

    // lock 안에서 부른다.
    private fun apply(event: RecordingEvent) {
        _state.update { RecordingReducer.reduce(it, event) }
        if (_state.value.phase != RecordingPhase.IDLE) _recoverable.value = emptyList()
    }

    // 앞서 맡긴 디스크 일(지우기 등)이 끝난 뒤에 남은 묶음을 다시 읽는다.
    private fun refreshRecoverable() {
        worker.launch {
            val found = runCatching { recoverableTakes() }.getOrDefault(emptyList())
            val offered = dropAlreadySaved(found)
            synchronized(lock) {
                val idle = _state.value.phase == RecordingPhase.IDLE && !busy
                _recoverable.value = if (idle) offered else emptyList()
            }
        }
    }

    /**
     * 기록 행까지 만들고 묶음을 지우기 전에 앱이 죽은 묶음(둔 녹음을 지워지지 않은 녹음 판이 이미 가리킨다)은 묻지 않고 지운다.
     * 같은 기록이 두 번 생기지 않게. 기록을 읽지 못하면 녹음을 둔 묶음은 이번에는 묻지 않는다(지우지도 않고 다음에 다시 본다).
     */
    private suspend fun dropAlreadySaved(found: List<Take>): List<Take> {
        if (found.none { it.committedAudio != null }) return found
        val live = runCatching { liveAudioNames() }.getOrNull()
            ?: return found.filter { it.committedAudio == null }
        return found.filter { take ->
            val saved = take.committedAudio != null && take.committedAudio in live
            if (saved && _state.value.takeId != take.id) runCatching { takes.delete(take.id) }
            !saved
        }
    }

    private fun RecordingEvent.endsWaiting(): Boolean =
        this is RecordingEvent.Started || this is RecordingEvent.Stopped ||
            this is RecordingEvent.Failed || this == RecordingEvent.Cleared

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    // 화면에서 누른 직후(앱이 앞에 있을 때)에만 부른다. 마이크 포그라운드 서비스는 앱이 뒤에 있으면 시작할 수 없다.
    private fun launchService(takeId: String): Boolean = try {
        ContextCompat.startForegroundService(
            appContext,
            RecordingService.intent(appContext, RecordingService.ACTION_START, takeId)
        )
        true
    } catch (e: RuntimeException) {
        // 뒤에서 시작하려 함(IllegalStateException), 권한 없음(SecurityException) 등.
        false
    }

    private fun sendToService(action: String, takeId: String? = null) {
        runCatching { appContext.startService(RecordingService.intent(appContext, action, takeId)) }
    }

    /**
     * take.aac를 녹음 보관 폴더에 두고 그 이름을 묶음에 적는다. 묶음에 이미 적어 둔 같은 녹음(크기가 같은 파일)이 있으면
     * 그것을 쓴다. 묶음은 지우지 않는다. 일꾼 스레드에서 부른다.
     */
    private fun placeInAudio(takeId: String, preview: File): SavedAudio? {
        val take = takes.load(takeId) ?: return null
        val scan = AdtsAudio.scan(preview)
        if (scan.frames == 0) return null
        val placed = take.committedAudio
            ?.let { name -> File(files.audioDir, name) }
            ?.takeIf { it.isFile && it.length() == preview.length() }
            ?: copyIntoAudio(preview).also { copy ->
                // 묶음이 그 사이 없어졌으면(지웠다) 둔 녹음도 거둔다.
                if (takes.update(takeId) { it.copy(committedAudio = copy.name) } == null) {
                    copy.delete()
                    return null
                }
            }
        return SavedAudio(
            fileName = placed.name,
            durationSec = (AdtsAudio.durationMs(scan) / 1000L).toInt().coerceAtLeast(1),
            sizeBytes = placed.length(),
            sha256 = sha256Hex(placed)
        )
    }

    // 임시 이름으로 다 복사한 뒤 이름을 바꾼다. 복사하다 죽으면 임시 파일만 남아(고아 파일 정리가 지운다) 반쪽 녹음을 쓰지 않는다.
    // 새로 만든 파일이라 수정 시각이 지금이어서, 이름을 적기 전에 고아 파일 정리가 돌아도 하루 동안은 지우지 않는다.
    private fun copyIntoAudio(source: File): File {
        val target = files.newAudioFile()
        val temp = File(target.parentFile, "${target.name}$TEMP_SUFFIX")
        try {
            source.copyTo(temp, overwrite = true)
            Files.move(temp.toPath(), target.toPath())
        } finally {
            temp.delete()
        }
        return target
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
    }

    companion object {
        const val MESSAGE_TOO_SHORT = "녹음이 너무 짧아요"
        const val MESSAGE_START_FAILED = "녹음을 시작하지 못했어요. 마이크를 확인해 주세요."
        const val MESSAGE_MIC_PERMISSION = "마이크 권한을 허용해야 녹음할 수 있어요."
        const val MESSAGE_FINISH_FAILED = "녹음을 마무리하지 못했어요. 녹음은 남겨 두었으니 잠시 뒤 다시 열어 주세요."
        const val MESSAGE_OPEN_FAILED = "녹음을 열지 못했어요. 잠시 뒤 다시 해 주세요."
        const val MESSAGE_NOT_FOUND = "녹음을 찾을 수 없어요."

        private const val TEMP_SUFFIX = ".tmp"
    }
}
