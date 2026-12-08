package com.syntaxerror.readingstamp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import java.io.File
import kotlinx.coroutines.flow.StateFlow

@Composable
fun rememberAudioPlayerManager(): AudioPlayerManager {
    val context = LocalContext.current
    val manager = remember { AudioPlayerManager(context) }
    DisposableEffect(manager) {
        onDispose { manager.release() }
    }
    return manager
}

fun formatMillis(ms: Long): String {
    val totalSec = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

/** 동그란 재생/일시정지 버튼. */
@Composable
fun PlayPauseButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = Color.White
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "일시정지" else "재생",
                modifier = Modifier.size(size * 0.55f)
            )
        }
    }
}

/** 재생기 하나가 파일 하나를 재생하는 상태(화면에 그릴 값). 그 파일이 재생기에 든 파일이 아니면 모두 처음 값이다. */
@Immutable
data class FilePlayback(
    val isCurrent: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * 재생기 [player]가 [file]을 재생하는 상태를 화면에서 읽는다. 재생기의 네 값(든 파일·재생 중·위치·길이)을 늘 모두 Compose가 지켜보는
 * 상태로 읽은 뒤에 고르므로, 재생을 시작하거나 ±5초로 옮기면 다시 그린다.
 *
 * 화면에서 [AudioPlayerManager.isCurrent]처럼 StateFlow의 value를 바로 읽으면 Compose가 지켜보지 않는다. 그 값이 거짓인 동안 `&&` 뒤의
 * 상태를 읽지 않으면 재생 전 화면은 재생기의 어느 값도 지켜보지 않아, 재생이 시작돼도 다시 그리지 않았다(작업 15 기기 확인 F1:
 * 소리는 나는데 "▶ 재생"·00:00·막대 그대로, [+5초]도 그대로).
 */
@Composable
fun collectPlayback(player: AudioPlayerManager, file: File?): FilePlayback =
    collectPlayback(file, player.currentPath, player.isPlaying, player.positionMs, player.durationMs)

@Composable
internal fun collectPlayback(
    file: File?,
    currentPath: StateFlow<String?>,
    isPlaying: StateFlow<Boolean>,
    positionMs: StateFlow<Long>,
    durationMs: StateFlow<Long>
): FilePlayback {
    val path by currentPath.collectAsStateWithLifecycle()
    val playing by isPlaying.collectAsStateWithLifecycle()
    val position by positionMs.collectAsStateWithLifecycle()
    val duration by durationMs.collectAsStateWithLifecycle()
    // 넷을 모두 읽은 다음에 고른다. 어느 값이 바뀌어도 다시 그린다.
    return filePlayback(file, path, playing, position, duration)
}

/** 재생기 값에서 [file]의 재생 상태를 고른다. [currentPath]가 [file]이 아니면 처음 값이다. */
private fun filePlayback(
    file: File?,
    currentPath: String?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long
): FilePlayback =
    if (file != null && currentPath == file.absolutePath) {
        FilePlayback(isCurrent = true, isPlaying = isPlaying, positionMs = positionMs, durationMs = durationMs)
    } else {
        FilePlayback()
    }

/** 재생 진행률 + 시간 표시. */
@Composable
fun AudioScrubber(
    player: AudioPlayerManager,
    file: File?,
    modifier: Modifier = Modifier
) {
    val playback = collectPlayback(player, file)
    val errorMessage by player.errorMessage.collectAsStateWithLifecycle()
    val total = playback.durationMs
    val pos = playback.positionMs
    val fraction = if (total > 0L) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f

    Column(modifier = modifier.fillMaxWidth()) {
        Slider(
            value = fraction,
            onValueChange = { value ->
                if (total > 0L) player.seekTo((value * total).toLong())
            },
            enabled = total > 0L,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatMillis(pos),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = formatMillis(total),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (errorMessage != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = errorMessage.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

/** 배속 선택 칩. */
@Composable
fun SpeedChips(
    options: List<Float>,
    selected: Float,
    onSelect: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { speed ->
            FilterChip(
                selected = kotlin.math.abs(selected - speed) < 0.01f,
                onClick = { onSelect(speed) },
                label = {
                    Text(
                        text = "${formatSpeed(speed)}x",
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                shape = RoundedCornerShape(50)
            )
        }
    }
}

fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()

/** 녹음 중 파형. */
@Composable
fun Waveform(
    amplitudes: List<Float>,
    modifier: Modifier = Modifier,
    barColor: Color = MaterialTheme.colorScheme.primary,
    height: Dp = 36.dp
) {
    Row(
        modifier = modifier.height(height),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        amplitudes.forEach { amplitude ->
            val barHeight = (4 + amplitude * (height.value - 6)).dp
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(barHeight)
                    .background(barColor, CircleShape)
            )
        }
    }
}

/** 녹음 상태 배지. */
@Composable
fun RecordingBadge(recording: Boolean, paused: Boolean) {
    val color = when {
        paused -> MaterialTheme.colorScheme.tertiary
        recording -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    val label = when {
        paused -> "일시정지"
        recording -> "녹음 중"
        else -> "대기"
    }
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.15f)) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(color, CircleShape)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
