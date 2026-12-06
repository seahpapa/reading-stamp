package com.syntaxerror.readingstamp.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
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
 * 재생/일시정지, ±5초 이동, 배속(0.8x/1.0x/1.2x), 진행률 스트림을 제공한다.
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

    fun isCurrent(file: File?): Boolean =
        file != null && _currentPath.value == file.absolutePath

    /** файл이 바뀌면 처음부터, 같은 файл이면 이어서 재생한다. */
    fun play(file: File, restart: Boolean = false) {
        if (released) return
        val exo = ensurePlayer()
        val path = file.absolutePath
        if (_currentPath.value != path || restart) {
            exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            exo.prepare()
            _positionMs.value = 0L
            _durationMs.value = 0L
            _currentPath.value = path
        }
        exo.playbackParameters = PlaybackParameters(_speed.value)
        exo.playWhenReady = true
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
        val exo = ExoPlayer.Builder(context.applicationContext).build()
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
        })
        player = exo
        return exo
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
}
