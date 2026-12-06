package com.syntaxerror.readingstamp.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** 녹음 결과. */
data class RecordedAudio(
    val file: File,
    val durationSec: Int
)

/**
 * AAC(.m4a) 녹음기.
 *
 * - 64kbps / 44.1kHz / 모노
 * - 일시정지·이어녹음 지원 (API 24+)
 * - 진폭(amplitude)을 실시간으로 흘려보내 파형 UI에 쓴다.
 */
class AudioRecorderManager(private val context: Context) {

    enum class State { IDLE, RECORDING, PAUSED }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L
    private var pausedAtMs: Long = 0L
    private var pausedTotalMs: Long = 0L
    private var tickerJob: Job? = null
    private var released = false

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _elapsedSec = MutableStateFlow(0)
    val elapsedSec: StateFlow<Int> = _elapsedSec.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    @SuppressLint("MissingPermission")
    fun start(file: File): Boolean {
        if (released || _state.value != State.IDLE) return false
        // prepare()/start() 중 예외가 나도 catch에서 확실히 해제할 수 있도록 지역 변수로 들고 있는다.
        var created: MediaRecorder? = null
        return try {
            val fresh = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            created = fresh
            // 마이크 점유 등으로 prepare()/start()가 실패해도 release()되도록 필드에 먼저 넘긴다.
            recorder = fresh
            fresh.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64_000)
                setAudioSamplingRate(44_100)
                setAudioChannels(1)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            outputFile = file
            startedAtMs = SystemClock.elapsedRealtime()
            pausedTotalMs = 0L
            pausedAtMs = 0L
            _elapsedSec.value = 0
            _amplitude.value = 0f
            _state.value = State.RECORDING
            startTicker()
            true
        } catch (t: Throwable) {
            // recorder 필드와 지역 변수 중 어느 쪽이든 네이티브 마이크 자원을 남기지 않는다.
            recorder = null
            runCatching { created?.reset() }
            runCatching { created?.release() }
            outputFile = null
            runCatching { file.delete() }
            _state.value = State.IDLE
            false
        }
    }

    fun pause() {
        if (_state.value != State.RECORDING) return
        runCatching { recorder?.pause() }.onSuccess {
            pausedAtMs = SystemClock.elapsedRealtime()
            _state.value = State.PAUSED
            _amplitude.value = 0f
        }
    }

    fun resume() {
        if (_state.value != State.PAUSED) return
        runCatching { recorder?.resume() }.onSuccess {
            if (pausedAtMs > 0L) {
                pausedTotalMs += SystemClock.elapsedRealtime() - pausedAtMs
            }
            pausedAtMs = 0L
            _state.value = State.RECORDING
        }
    }

    /** 녹음을 끝내고 결과를 돌려준다. 너무 짧아 실패하면 null. */
    fun stop(): RecordedAudio? {
        if (_state.value == State.IDLE) return null
        val file = outputFile
        val durationMs = currentElapsedMs()
        val stopped = runCatching { recorder?.stop() }.isSuccess
        val durationSec = (durationMs / 1000L).toInt().coerceAtLeast(1)
        releaseRecorder()
        stopTicker()
        _state.value = State.IDLE
        _amplitude.value = 0f
        _elapsedSec.value = 0
        outputFile = null
        if (!stopped || file == null || !file.exists() || file.length() < 1024L) {
            runCatching { file?.delete() }
            return null
        }
        return RecordedAudio(file = file, durationSec = durationSec)
    }

    /** 녹음을 버린다(파일도 삭제). */
    fun cancel() {
        if (_state.value == State.IDLE) {
            runCatching { outputFile?.delete() }
            outputFile = null
            return
        }
        runCatching { recorder?.stop() }
        releaseRecorder()
        stopTicker()
        runCatching { outputFile?.delete() }
        outputFile = null
        _state.value = State.IDLE
        _amplitude.value = 0f
        _elapsedSec.value = 0
    }

    fun release() {
        released = true
        if (_state.value != State.IDLE) {
            runCatching { recorder?.stop() }
            runCatching { outputFile?.delete() }
        }
        outputFile = null
        releaseRecorder()
        stopTicker()
        _state.value = State.IDLE
        scope.cancel()
    }

    // -------------------------------------------------------------- internal

    private fun currentElapsedMs(): Long {
        if (startedAtMs == 0L) return 0L
        val now = SystemClock.elapsedRealtime()
        val pausedNow = if (_state.value == State.PAUSED && pausedAtMs > 0L) {
            now - pausedAtMs
        } else {
            0L
        }
        return (now - startedAtMs - pausedTotalMs - pausedNow).coerceAtLeast(0L)
    }

    private fun startTicker() {
        stopTicker()
        tickerJob = scope.launch {
            while (isActive) {
                _elapsedSec.value = (currentElapsedMs() / 1000L).toInt()
                val raw = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                _amplitude.value = if (_state.value == State.RECORDING) {
                    (raw / 32767f).coerceIn(0f, 1f)
                } else {
                    0f
                }
                delay(100)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun releaseRecorder() {
        val target = recorder
        recorder = null
        runCatching { target?.reset() }
        runCatching { target?.release() }
    }
}

