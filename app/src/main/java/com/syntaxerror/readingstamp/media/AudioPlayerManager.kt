package com.syntaxerror.readingstamp.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Media3 ExoPlayer 기반 재생기.
 * 재생/일시정지, ±5초 이동, 배속, 진행률 스트림을 제공한다. 이어폰이 빠지면 멈춘다.
 */
class AudioPlayerManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var player: ExoPlayer? = null
    private var tickerJob: Job? = null
    private var released = false

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _speed = MutableStateFlow(1.0f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _currentPath = MutableStateFlow<String?>(null)
    val currentPath: StateFlow<String?> = _currentPath.asStateFlow()

    /** 재생 오류 안내 문구. null이면 정상. UI에서 안내 배너로 보여 준다. */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * [file]이 재생기에 든 파일인가. StateFlow의 value를 바로 읽으므로 Compose가 지켜보지 않는다. 그래서 화면에서는 쓰지 않고
     * `collectPlayback`(ui.components)으로 읽는다(작업 15 기기 확인 F1).
     */
    private fun isCurrent(file: File?): Boolean =
        file != null && _currentPath.value == file.absolutePath

    /** 재생 오류 안내를 닫을 때 사용한다. */
    fun clearError() {
        _errorMessage.value = null
    }

    /**
     * 재생 단추. 무엇을 할지는 [PlaybackActions.forPlayTap]이 정한다: 다른 파일이거나 오류 뒤면 새로 준비하고,
     * 끝까지 들은 뒤면 처음부터, 같은 파일이면 멈춘 곳에서 이어 재생한다. 오류 뒤 다시 시도도 이 길로 온다.
     */
    fun play(file: File) {
        if (released) return
        // 파일이 없거나 비어 있으면 플레이어를 준비하기 전에 바로 알려 준다.
        if (!file.exists() || file.length() == 0L) {
            _isPlaying.value = false
            stopTicker()
            _positionMs.value = 0L
            _durationMs.value = 0L
            _currentPath.value = null
            _errorMessage.value = "녹음 파일을 찾을 수 없어요. 파일이 지워졌거나 손상되었을 수 있어요."
            return
        }
        val exo = ensurePlayer()
        val path = file.absolutePath
        // 재생을 다시 시도할 때는 이전 오류 안내를 지운다(또 실패하면 리스너가 다시 채운다).
        _errorMessage.value = null
        val action = PlaybackActions.forPlayTap(
            playbackState = exo.playbackState,
            hasError = exo.playerError != null,
            sameItem = _currentPath.value == path
        )
        when (action) {
            PlayTapAction.PREPARE_AND_PLAY -> {
                exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                exo.prepare()
                _positionMs.value = 0L
                _durationMs.value = 0L
                _currentPath.value = path
            }

            PlayTapAction.SEEK_START_AND_PLAY -> {
                exo.seekTo(0)
                _positionMs.value = 0L
            }

            PlayTapAction.PLAY -> Unit
        }
        exo.playbackParameters = PlaybackParameters(_speed.value)
        exo.play()
        _isPlaying.value = true
        startTicker()
    }

    fun toggle(file: File) {
        if (isCurrent(file) && _isPlaying.value) pause() else play(file)
    }

    fun pause() {
        player?.pause()
        _isPlaying.value = false
        updatePosition()
    }

    fun seekBy(deltaMs: Long) {
        val exo = player ?: return
        val duration = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (exo.currentPosition + deltaMs).coerceIn(0L, duration)
        exo.seekTo(target)
        _positionMs.value = target
    }

    fun seekTo(positionMs: Long) {
        val exo = player ?: return
        val duration = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = positionMs.coerceIn(0L, duration)
        exo.seekTo(target)
        _positionMs.value = target
    }

    fun setSpeed(speed: Float) {
        val safe = speed.coerceIn(0.5f, 1.5f)
        _speed.value = safe
        player?.playbackParameters = PlaybackParameters(safe)
    }

    fun stop() {
        player?.pause()
        player?.clearMediaItems()
        _currentPath.value = null
        _isPlaying.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
        _errorMessage.value = null
        tickerJob?.cancel()
        tickerJob = null
    }

    fun release() {
        released = true
        tickerJob?.cancel()
        tickerJob = null
        runCatching { player?.release() }
        player = null
        scope.cancel()
    }

    // -------------------------------------------------------------- internal

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val appContext = context.applicationContext
        val exo = ExoPlayer.Builder(appContext, DefaultMediaSourceFactory(appContext, extractorsFactory()))
            // 오디오 포커스를 따른다: 전화·다른 앱 소리가 나면 멈춘다. 말소리라 소리를 줄이는 대신 멈춘다.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            // 이어폰이 빠지면 스피커로 이어 가지 않고 멈춘다.
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
                if (isPlaying) startTicker() else updatePosition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        _durationMs.value = exo.duration.coerceAtLeast(0L)
                    }

                    Player.STATE_ENDED -> {
                        _isPlaying.value = false
                        _positionMs.value = _durationMs.value
                    }
                }
            }

            /**
             * 파일이 손상되었거나 사라진 경우가 여기로 온다.
             * 재생 상태·진행률 타이머를 초기화하고, UI가 안내할 수 있도록 오류 문구를 남긴다.
             */
            override fun onPlayerError(error: PlaybackException) {
                _isPlaying.value = false
                _positionMs.value = 0L
                _durationMs.value = 0L
                stopTicker()
                _errorMessage.value = describePlaybackError(error)
            }
        })
        player = exo
        return exo
    }

    private fun describePlaybackError(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
            "녹음 파일을 열 수 없어요. 파일이 지워졌는지 확인해 주세요."

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            "녹음 파일이 손상되어 재생할 수 없어요."

        else -> "녹음 파일을 재생하지 못했어요. 잠시 후 다시 시도해 주세요."
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun updatePosition() {
        val exo = player ?: return
        _positionMs.value = exo.currentPosition.coerceAtLeast(0L)
        _durationMs.value = exo.duration.coerceAtLeast(0L)
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val exo = player
                if (exo != null) {
                    _positionMs.value = exo.currentPosition.coerceAtLeast(0L)
                    if (exo.duration > 0) _durationMs.value = exo.duration
                    if (!exo.isPlaying) _isPlaying.value = false
                }
                if (!_isPlaying.value) break
                delay(200)
            }
        }
    }

    companion object {
        /**
         * 녹음 파일을 읽는 추출기 설정. 새 녹음(ADTS `.aac`)은 기본 설정으로는 넘길 수 없고 길이도 몰라서 ±5초·진행 막대가
         * 처음으로 돌아가므로, 고정 비트레이트로 보고 넘기게 한다(녹음은 64kbps AAC라 어림이 맞다). 옛 `.m4a`는 그대로다.
         */
        internal fun extractorsFactory(): ExtractorsFactory =
            DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
    }
}
