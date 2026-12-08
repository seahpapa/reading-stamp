package com.syntaxerror.readingstamp.media.recording

import java.io.File

/** 녹음이 지금 어디까지 왔나. STOPPED는 조각을 이은 미리 듣기 파일이 있고 저장이나 다시 녹음만 남은 때다. */
enum class RecordingPhase { IDLE, RECORDING, PAUSED, STOPPED }

/** 아이가 누르지 않았는데 녹음이 멈춘 까닭. */
enum class InterruptReason {
    /** 전화 등 다른 소리가 오디오 포커스를 가져갔다. */
    FOCUS_LOSS,

    /** 다른 앱이 마이크를 가져가 이 녹음에는 소리가 들어오지 않는다(API 29+). */
    MIC_TAKEN
}

/**
 * 화면이 보는 녹음 상태. 앱에 하나뿐인 녹음([RecorderHub])의 상태라서 오늘 읽기와 상세 화면이 같은 것을 본다.
 *
 * @property takeId 녹음 묶음 id. 녹음을 시작하기 전(IDLE)에는 null.
 * @property sessionId 다시 녹음(RERECORD)일 때 그 기록의 id.
 * @property elapsedMs 녹음한 시간(ms). 일시정지한 동안은 늘지 않는다.
 * @property warning 9분이 넘었다("1분 남았어요").
 * @property limitReached 10분이 됐다. 녹음은 저절로 멈춘다.
 * @property interrupted 전화·다른 앱 때문에 멈췄을 때 그 까닭. 아이가 멈췄으면 null.
 * @property previewFile 멈춘 뒤(STOPPED) 미리 들을 파일.
 * @property error 녹음이 실패했을 때 보일 말. 다음에 녹음을 시작하면 지운다.
 */
data class RecordingUiState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val takeId: String? = null,
    val purpose: TakePurpose? = null,
    val sessionId: String? = null,
    val elapsedMs: Long = 0,
    val warning: Boolean = false,
    val limitReached: Boolean = false,
    val interrupted: InterruptReason? = null,
    val previewFile: File? = null,
    val error: String? = null
)

/** 녹음 서비스가 [RecorderHub]에 알리는 일. */
sealed interface RecordingEvent {

    /** 조각 하나를 녹음하기 시작했다. [baseMs]는 그 앞 조각들이 이미 녹음한 시간이다. */
    data class Started(
        val takeId: String,
        val purpose: TakePurpose,
        val sessionId: String?,
        val baseMs: Long
    ) : RecordingEvent

    /** 아이가 일시정지했다. */
    data object Paused : RecordingEvent

    /** 일시정지했던 녹음을 이어서 한다. */
    data object Resumed : RecordingEvent

    /** 아이가 누르지 않았는데 [reason] 때문에 일시정지했다. */
    data class Interrupted(val reason: InterruptReason) : RecordingEvent

    /** 아이가 [이어서]를 눌렀지만 [reason] 때문에(통화 중이라 오디오 포커스를 받지 못했다) 이어서 하지 못했다. */
    data class ResumeRefused(val reason: InterruptReason) : RecordingEvent

    /** 녹음한 시간. 서비스가 250ms마다 보낸다. */
    data class Tick(val elapsedMs: Long) : RecordingEvent

    /** 녹음을 끝내고 조각을 이었다. [previewFile]로 미리 듣는다. */
    data class Stopped(val previewFile: File) : RecordingEvent

    /** 녹음이 실패했다. [message]를 아이에게 보인다. */
    data class Failed(val message: String) : RecordingEvent

    /** 녹음을 저장했거나 버렸다. 처음 상태로 돌아간다. */
    data object Cleared : RecordingEvent
}

/**
 * 녹음 상태 규칙. 같은 상태와 일이면 언제나 같은 결과다.
 *
 * - [RecordingEvent.Tick]은 녹음 중(RECORDING)일 때만 받는다. 그래서 일시정지한 동안은 시간·"1분 남았어요"·끝 표시가
 *   그대로다.
 * - [RecordingEvent.Interrupted]는 녹음 중일 때만 일시정지로 바꾸고 까닭을 남긴다. 이미 멈춰 있으면 아무것도 바꾸지 않는다.
 * - [RecordingEvent.ResumeRefused]는 일시정지인 채로 까닭만 남긴다(통화 중에 [이어서]를 눌렀다). 일시정지가 아니면 무시한다.
 * - [RecordingEvent.Resumed]는 일시정지를 녹음 중으로 바꾸고 까닭을 지운다.
 * - [RecordingEvent.Stopped]는 미리 듣기 상태로 바꾼다. 어떤 녹음이었는지와 녹음한 시간은 저장할 때까지 남는다.
 *   녹음 묶음을 모르는 상태(시작 전)에서 온 멈춤은 무시한다.
 * - [RecordingEvent.Failed]는 처음 상태로 돌아가 까닭만 남기고, [RecordingEvent.Cleared]는 처음 상태로 돌아간다.
 */
object RecordingReducer {

    fun reduce(state: RecordingUiState, event: RecordingEvent): RecordingUiState = when (event) {
        is RecordingEvent.Started -> RecordingUiState(
            phase = RecordingPhase.RECORDING,
            takeId = event.takeId,
            purpose = event.purpose,
            sessionId = event.sessionId,
            elapsedMs = event.baseMs,
            warning = event.baseMs >= RecordingLimits.WARN_AT_MS,
            limitReached = event.baseMs >= RecordingLimits.MAX_MS
        )

        RecordingEvent.Paused ->
            if (state.phase == RecordingPhase.RECORDING) {
                state.copy(phase = RecordingPhase.PAUSED, interrupted = null)
            } else {
                state
            }

        RecordingEvent.Resumed ->
            if (state.phase == RecordingPhase.PAUSED || state.phase == RecordingPhase.RECORDING) {
                state.copy(phase = RecordingPhase.RECORDING, interrupted = null)
            } else {
                state
            }

        is RecordingEvent.Interrupted ->
            if (state.phase == RecordingPhase.RECORDING) {
                state.copy(phase = RecordingPhase.PAUSED, interrupted = event.reason)
            } else {
                state
            }

        // 아이가 막 누른 [이어서]에 대한 답이라, 스스로 멈춘 뒤에도 까닭을 보인다(그래야 왜 이어지지 않는지 안다).
        is RecordingEvent.ResumeRefused ->
            if (state.phase == RecordingPhase.PAUSED) {
                state.copy(interrupted = event.reason)
            } else {
                state
            }

        is RecordingEvent.Tick ->
            if (state.phase == RecordingPhase.RECORDING) {
                state.copy(
                    elapsedMs = event.elapsedMs,
                    warning = event.elapsedMs >= RecordingLimits.WARN_AT_MS,
                    limitReached = event.elapsedMs >= RecordingLimits.MAX_MS
                )
            } else {
                state
            }

        // 어떤 녹음인지 모르는 미리 듣기는 저장도 버리기도 할 수 없다. 시작(Started) 없이 온 멈춤은 받지 않는다.
        is RecordingEvent.Stopped ->
            if (state.takeId == null) {
                state
            } else {
                state.copy(
                    phase = RecordingPhase.STOPPED,
                    previewFile = event.previewFile,
                    interrupted = null
                )
            }

        is RecordingEvent.Failed -> RecordingUiState(error = event.message)

        RecordingEvent.Cleared -> RecordingUiState()
    }
}
